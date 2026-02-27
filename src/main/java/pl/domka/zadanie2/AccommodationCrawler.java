package pl.domka.zadanie2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AccommodationCrawler {
    private static final Logger LOGGER = LoggerFactory.getLogger(AccommodationCrawler.class);
    private static final String SEARCH_PAYLOAD_MARKER = "{\"data\":{\"presentation\":{\"__typename\":\"RootPresentationContainer\",\"staysSearch\"";
    private static final Pattern RATING_REVIEWS_PATTERN =
            Pattern.compile("([0-9]+(?:[.,][0-9]+)?)\\s*\\(([^)]+)\\)");
    private static final Pattern NUMBER_TOKEN_PATTERN = Pattern.compile("([0-9][0-9.,\\s]*)");
    private static final Pattern STAY_EMBED_PATTERN = Pattern.compile(
            "\"stayEmbedData\":\\{\"__typename\":\"StayEmbedData\",\"id\":\"(\\d+)\",\"name\":\"(.*?)\".*?\"propertyType\":\"(.*?)\".*?\"reviewCount\":(\\d+),\"starRating\":([0-9.]+)",
            Pattern.DOTALL
    );
    private static final Pattern PREVIEW_AMENITIES_PATTERN = Pattern.compile(
            "\"previewAmenitiesGroups\":\\[(.*?)\\],\"seeAllAmenitiesGroups\"",
            Pattern.DOTALL
    );
    private static final Pattern AMENITY_TITLE_PATTERN = Pattern.compile("\"title\":\"(.*?)\"");

    private final AppConfig config;
    private final CrawlStats stats;
    private final HttpFetcher fetcher;
    private final ObjectMapper objectMapper;

    public AccommodationCrawler(AppConfig config) {
        this.config = config;
        this.stats = new CrawlStats();
        this.fetcher = new HttpFetcher(
                config.timeoutMs(),
                config.retries(),
                stats,
                new SimpleRateLimiter(config.rateLimitMs())
        );
        this.objectMapper = new ObjectMapper();
    }

    public AccommodationCrawlResult crawl() {
        Map<String, AccommodationStub> stubs = collectListResults();
        List<AccommodationRecord> records = fetchDetails(stubs);
        stats.finish();
        return new AccommodationCrawlResult(records, stats);
    }

    private Map<String, AccommodationStub> collectListResults() {
        Map<String, AccommodationStub> stubs = new LinkedHashMap<>();
        String cursor = null;
        Set<String> visitedCursors = new LinkedHashSet<>();

        while (stats.listPages() < config.maxPages() && stubs.size() < config.maxRecords()) {
            String pageUrl = withCursor(config.seedUrl(), cursor);
            LOGGER.info("List page {}: {}", stats.listPages() + 1, pageUrl);

            try {
                String html = fetcher.getBody(pageUrl);
                stats.incrementListPages();
                JsonNode payload = extractSearchPayload(html);
                if (payload == null) {
                    LOGGER.warn("Nie znaleziono payloadu searchResults na stronie: {}", pageUrl);
                    break;
                }

                JsonNode searchResults = findFirstArray(payload, "searchResults");
                if (searchResults == null || !searchResults.isArray()) {
                    LOGGER.warn("Brak tablicy searchResults na stronie: {}", pageUrl);
                    break;
                }

                for (JsonNode item : searchResults) {
                    stats.incrementListItems();
                    AccommodationStub stub = parseStub(item);
                    if (stub == null) {
                        continue;
                    }

                    if (stubs.containsKey(stub.id())) {
                        stats.incrementDuplicates();
                        continue;
                    }
                    stubs.put(stub.id(), stub);

                    if (stubs.size() >= config.maxRecords()) {
                        break;
                    }
                }

                String next = findFirstText(payload, "nextPageCursor");
                if (next == null || next.isBlank() || visitedCursors.contains(next)) {
                    break;
                }
                visitedCursors.add(next);
                cursor = next;
            } catch (IOException ex) {
                LOGGER.error("Cannot fetch list page {}: {}", pageUrl, ex.getMessage());
                break;
            }
        }
        return stubs;
    }

    private List<AccommodationRecord> fetchDetails(Map<String, AccommodationStub> stubs) {
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, config.detailThreads()));
        List<Future<AccommodationRecord>> futures = new ArrayList<>();

        for (AccommodationStub stub : stubs.values()) {
            futures.add(pool.submit(() -> fetchDetail(stub)));
        }

        List<AccommodationRecord> records = new ArrayList<>();
        for (Future<AccommodationRecord> future : futures) {
            try {
                AccommodationRecord record = future.get();
                if (record != null) {
                    records.add(record);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                LOGGER.error("Interrupted while waiting for accommodation details");
            } catch (ExecutionException ex) {
                LOGGER.error("Accommodation detail task failed: {}", ex.getMessage());
            }
        }
        pool.shutdown();
        return records;
    }

    private AccommodationRecord fetchDetail(AccommodationStub stub) {
        try {
            String html = fetcher.getBody(stub.url());
            DetailData detail = parseDetail(html);
            stats.incrementDetailFetched();
            return new AccommodationRecord(
                    stub.id(),
                    fallback(detail.name(), stub.name()),
                    config.hotelCity(),
                    config.hotelCountry(),
                    stub.price(),
                    detail.rating() > 0 ? detail.rating() : stub.rating(),
                    detail.reviews() > 0 ? detail.reviews() : stub.reviews(),
                    stub.url(),
                    fallback(detail.type(), "Unknown type"),
                    detail.amenities(),
                    Instant.now()
            );
        } catch (IOException ex) {
            stats.incrementDetailFailed();
            LOGGER.warn("Cannot fetch detail {}: {}", stub.url(), ex.getMessage());
            return null;
        }
    }

    private AccommodationStub parseStub(JsonNode item) {
        JsonNode listing = item.path("demandStayListing");
        String encodedId = listing.path("id").asText(null);
        String id = decodeDemandId(encodedId);
        if (id == null || id.isBlank()) {
            return null;
        }

        String name = listing.path("description").path("name").path("localizedStringWithTranslationPreference").asText("");
        BigDecimal price = parsePrice(item.path("structuredDisplayPrice").path("primaryLine").path("price").asText(""));
        RatingReviews rr = parseRatingAndReviews(item.path("avgRatingLocalized").asText(""));
        String url = "https://www.airbnb.com/rooms/" + id;

        return new AccommodationStub(id, fallback(name, "Unknown listing"), price, rr.rating(), rr.reviews(), url);
    }

    private DetailData parseDetail(String html) {
        String name = null;
        String type = null;
        double rating = 0.0d;
        int reviews = 0;

        Matcher stayMatcher = STAY_EMBED_PATTERN.matcher(html);
        if (stayMatcher.find()) {
            name = decodeJsonString(stayMatcher.group(2));
            type = decodeJsonString(stayMatcher.group(3));
            reviews = safeInt(stayMatcher.group(4), 0);
            rating = safeDouble(stayMatcher.group(5), 0.0d);
        }

        List<String> amenities = new ArrayList<>();
        Matcher previewMatcher = PREVIEW_AMENITIES_PATTERN.matcher(html);
        if (previewMatcher.find()) {
            Set<String> unique = new LinkedHashSet<>();
            Matcher titleMatcher = AMENITY_TITLE_PATTERN.matcher(previewMatcher.group(1));
            while (titleMatcher.find()) {
                String title = decodeJsonString(titleMatcher.group(1)).trim();
                if (!title.isBlank() && !"null".equalsIgnoreCase(title)) {
                    unique.add(title);
                }
            }
            amenities.addAll(unique.stream().limit(10).toList());
        }

        return new DetailData(name, type, rating, reviews, amenities);
    }

    private JsonNode extractSearchPayload(String html) {
        String json = extractJsonObject(html, SEARCH_PAYLOAD_MARKER);
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (IOException ex) {
            LOGGER.warn("Cannot parse search payload JSON: {}", ex.getMessage());
            return null;
        }
    }

    private String extractJsonObject(String source, String marker) {
        int start = source.indexOf(marker);
        if (start < 0) {
            return null;
        }

        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < source.length(); i++) {
            char c = source.charAt(i);

            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }

            if (c == '"') {
                inString = true;
                continue;
            }
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    private JsonNode findFirstArray(JsonNode node, String fieldName) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.has(fieldName) && node.get(fieldName).isArray()) {
            return node.get(fieldName);
        }
        if (node.isObject()) {
            var fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                JsonNode found = findFirstArray(entry.getValue(), fieldName);
                if (found != null) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                JsonNode found = findFirstArray(item, fieldName);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private String findFirstText(JsonNode node, String fieldName) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.has(fieldName) && node.get(fieldName).isTextual()) {
            return node.get(fieldName).asText();
        }
        if (node.isObject()) {
            var fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                String found = findFirstText(entry.getValue(), fieldName);
                if (found != null) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                String found = findFirstText(item, fieldName);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private String decodeDemandId(String encodedId) {
        if (encodedId == null || encodedId.isBlank()) {
            return null;
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(encodedId), StandardCharsets.UTF_8);
            int idx = decoded.lastIndexOf(':');
            if (idx >= 0 && idx + 1 < decoded.length()) {
                return decoded.substring(idx + 1);
            }
            return decoded.replaceAll("[^0-9]", "");
        } catch (IllegalArgumentException ex) {
            return encodedId.replaceAll("[^0-9]", "");
        }
    }

    private String withCursor(String baseUrl, String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return baseUrl;
        }
        String encoded = URLEncoder.encode(cursor, StandardCharsets.UTF_8);
        if (baseUrl.contains("?")) {
            return baseUrl + "&cursor=" + encoded;
        }
        return baseUrl + "?cursor=" + encoded;
    }

    private BigDecimal parsePrice(String raw) {
        if (raw == null || raw.isBlank()) {
            return BigDecimal.ZERO;
        }
        Matcher matcher = NUMBER_TOKEN_PATTERN.matcher(raw);
        if (!matcher.find()) {
            return BigDecimal.ZERO;
        }
        String token = matcher.group(1).replace(" ", "");
        if (token.contains(",") && !token.contains(".")) {
            int idx = token.lastIndexOf(',');
            int decimals = token.length() - idx - 1;
            if (decimals == 3) {
                token = token.replace(",", "");
            } else {
                token = token.replace(",", ".");
            }
        } else if (token.contains(",") && token.contains(".")) {
            if (token.lastIndexOf(',') > token.lastIndexOf('.')) {
                token = token.replace(".", "").replace(",", ".");
            } else {
                token = token.replace(",", "");
            }
        }
        try {
            return new BigDecimal(token);
        } catch (NumberFormatException ex) {
            return BigDecimal.ZERO;
        }
    }

    private RatingReviews parseRatingAndReviews(String raw) {
        if (raw == null || raw.isBlank()) {
            return new RatingReviews(0.0d, 0);
        }
        Matcher matcher = RATING_REVIEWS_PATTERN.matcher(raw);
        if (!matcher.find()) {
            return new RatingReviews(0.0d, 0);
        }
        double rating = safeDouble(matcher.group(1).replace(",", "."), 0.0d);
        int reviews = safeInt(matcher.group(2).replaceAll("[^0-9]", ""), 0);
        return new RatingReviews(rating, reviews);
    }

    private String decodeJsonString(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return objectMapper.readValue("\"" + raw.replace("\"", "\\\"") + "\"", String.class);
        } catch (Exception ex) {
            return raw;
        }
    }

    private String fallback(String primary, String fallback) {
        if (primary == null || primary.isBlank()) {
            return fallback;
        }
        return primary;
    }

    private int safeInt(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception ex) {
            return fallback;
        }
    }

    private double safeDouble(String raw, double fallback) {
        try {
            return Double.parseDouble(raw.trim());
        } catch (Exception ex) {
            return fallback;
        }
    }

    private record AccommodationStub(
            String id,
            String name,
            BigDecimal price,
            double rating,
            int reviews,
            String url
    ) {
    }

    private record RatingReviews(double rating, int reviews) {
    }

    private record DetailData(String name, String type, double rating, int reviews, List<String> amenities) {
    }
}
