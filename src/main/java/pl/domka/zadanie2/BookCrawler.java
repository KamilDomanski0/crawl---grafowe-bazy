package pl.domka.zadanie2;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BookCrawler {
    private static final Logger LOGGER = LoggerFactory.getLogger(BookCrawler.class);
    private static final Pattern YEAR_PATTERN = Pattern.compile("(\\d{4})");

    private final AppConfig config;
    private final CrawlStats stats;
    private final OpenLibraryClient openLibraryClient;

    public BookCrawler(AppConfig config) {
        this.config = config;
        this.stats = new CrawlStats();
        this.openLibraryClient = new OpenLibraryClient(config, stats);
    }

    public CrawlResult crawl() {
        Map<String, BookStub> stubs = collectFromListPages();
        List<BookRecord> books = fetchDetails(stubs);
        stats.finish();
        return new CrawlResult(books, stats);
    }

    private Map<String, BookStub> collectFromListPages() {
        Map<String, BookStub> stubs = new LinkedHashMap<>();

        for (int page = 1; page <= config.maxPages() && stubs.size() < config.maxRecords(); page++) {
            try {
                LOGGER.info("List page {}: {} (q={})", page, config.seedUrl(), config.openLibraryQuery());
                JsonNode root = openLibraryClient.search(config.openLibraryQuery(), page, config.openLibraryPageSize());
                stats.incrementListPages();

                JsonNode docs = root.path("docs");
                if (!docs.isArray() || docs.isEmpty()) {
                    break;
                }

                for (JsonNode doc : docs) {
                    stats.incrementListItems();
                    String workKey = text(doc, "key");
                    if (workKey.isBlank()) {
                        continue;
                    }
                    if (stubs.containsKey(workKey)) {
                        stats.incrementDuplicates();
                        continue;
                    }

                    String title = nonBlank(text(doc, "title"), workKey);
                    String author = firstFromArrayOrNull(doc, "author_name");
                    Integer year = intOrNull(doc.path("first_publish_year"));
                    String publisher = firstFromArrayOrNull(doc, "publisher");
                    String isbn = firstFromArrayOrNull(doc, "isbn");
                    Integer editionCount = intOrNull(doc.path("edition_count"));
                    Double ratingAverage = doubleOrNull(doc.path("ratings_average"));
                    String url = "https://openlibrary.org" + workKey;
                    stubs.put(workKey, new BookStub(
                            workKey,
                            title,
                            author,
                            year,
                            publisher,
                            isbn,
                            editionCount,
                            ratingAverage,
                            url
                    ));

                    if (stubs.size() >= config.maxRecords()) {
                        break;
                    }
                }
            } catch (IOException ex) {
                LOGGER.error("Cannot fetch OpenLibrary list page {}: {}", page, ex.getMessage());
                break;
            }
        }
        return stubs;
    }

    private List<BookRecord> fetchDetails(Map<String, BookStub> stubs) {
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, config.detailThreads()));
        List<Future<BookRecord>> futures = new ArrayList<>();

        for (BookStub stub : stubs.values()) {
            futures.add(pool.submit(() -> fetchDetail(stub)));
        }

        List<BookRecord> books = new ArrayList<>();
        for (Future<BookRecord> future : futures) {
            try {
                BookRecord record = future.get();
                if (record != null) {
                    books.add(record);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                LOGGER.error("Interrupted while waiting for details");
            } catch (ExecutionException ex) {
                LOGGER.error("Detail task failed: {}", ex.getMessage());
            }
        }
        pool.shutdown();
        return books;
    }

    private BookRecord fetchDetail(BookStub stub) {
        try {
            JsonNode detail = openLibraryClient.firstEdition(stub.workKey());
            JsonNode edition = detail.path("entries").isArray() && !detail.path("entries").isEmpty()
                    ? detail.path("entries").get(0)
                    : null;

            String title = edition == null ? stub.title() : nonBlank(text(edition, "title"), stub.title());
            String publisher = stub.publisher();
            String isbn = stub.isbn();
            Integer year = stub.year();
            if (edition != null) {
                String publisherFromEdition = firstFromArrayOrNull(edition, "publishers");
                if (publisherFromEdition != null) {
                    publisher = publisherFromEdition;
                }
                String isbn13 = firstFromArrayOrNull(edition, "isbn_13");
                String isbn10 = firstFromArrayOrNull(edition, "isbn_10");
                if (isbn13 != null && !isbn13.isBlank()) {
                    isbn = isbn13;
                } else if (isbn10 != null && !isbn10.isBlank()) {
                    isbn = isbn10;
                }
                year = extractYear(text(edition, "publish_date"), year);
            }

            BookRecord record = new BookRecord(
                    idFromWorkKey(stub.workKey()),
                    title,
                    stub.author(),
                    year,
                    isbn,
                    publisher,
                    stub.url(),
                    stub.editionCount(),
                    stub.ratingAverage(),
                    Instant.now()
            );
            stats.incrementDetailFetched();
            return record;
        } catch (IOException ex) {
            stats.incrementDetailFailed();
            LOGGER.warn("Cannot fetch OpenLibrary detail {}: {}", stub.url(), ex.getMessage());
            return null;
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return "";
        }
        return value.asText("");
    }

    private String firstFromArrayOrNull(JsonNode node, String field) {
        JsonNode arr = node.path(field);
        if (!arr.isArray() || arr.isEmpty()) {
            return null;
        }
        String value = arr.get(0).asText("").trim();
        return value.isBlank() ? null : value;
    }

    private Integer intOrNull(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isInt() || node.isLong()) {
            return node.asInt();
        }
        try {
            return Integer.parseInt(node.asText().trim());
        } catch (Exception ex) {
            return null;
        }
    }

    private Double doubleOrNull(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        try {
            return Double.parseDouble(node.asText().trim());
        } catch (Exception ex) {
            return null;
        }
    }

    private Integer extractYear(String publishDate, Integer fallback) {
        if (publishDate == null || publishDate.isBlank()) {
            return fallback;
        }
        Matcher m = YEAR_PATTERN.matcher(publishDate);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    private String idFromWorkKey(String workKey) {
        return workKey == null ? "" : workKey.replace("/works/", "");
    }

    private String nonBlank(String value, String fallback) {
        if (value == null || value.trim().isBlank()) {
            return fallback;
        }
        return value.trim();
    }

    private record BookStub(
            String workKey,
            String title,
            String author,
            Integer year,
            String publisher,
            String isbn,
            Integer editionCount,
            Double ratingAverage,
            String url
    ) {
    }
}
