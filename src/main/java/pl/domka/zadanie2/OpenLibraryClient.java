package pl.domka.zadanie2;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

public class OpenLibraryClient {
    private static final Logger LOGGER = LoggerFactory.getLogger(OpenLibraryClient.class);

    private final HttpClient client;
    private final ObjectMapper mapper;
    private final int timeoutMs;
    private final int retries;
    private final CrawlStats stats;
    private final SimpleRateLimiter rateLimiter;
    private final String userAgent;
    private final String email;

    public OpenLibraryClient(AppConfig config, CrawlStats stats) {
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(config.timeoutMs()))
                .build();
        this.mapper = new ObjectMapper();
        this.timeoutMs = config.timeoutMs();
        this.retries = config.retries();
        this.stats = stats;
        this.rateLimiter = new SimpleRateLimiter(config.rateLimitMs());
        // OpenLibrary asks API clients to identify themselves in requests.
        this.userAgent = "Zadanie2Crawler/1.0 (This program is a university project and will not be run frequently)";
        this.email = config.openLibraryEmail();
    }

    public JsonNode search(String query, int page, int limit) throws IOException {
        String encodedQuery = URLEncoder.encode(query, StandardCharsets.UTF_8);
        String url = "https://openlibrary.org/search.json?q=" + encodedQuery
                + "&page=" + page
                + "&limit=" + limit
                + "&fields=key,title,author_name,first_publish_year,publisher,isbn,edition_count,number_of_pages_median,ratings_average";
        return getJson(url);
    }

    public JsonNode firstEdition(String workKey) throws IOException {
        String normalized = workKey.startsWith("/") ? workKey : "/" + workKey;
        String url = "https://openlibrary.org" + normalized + "/editions.json?limit=1";
        return getJson(url);
    }

    private JsonNode getJson(String url) throws IOException {
        IOException lastException = null;
        for (int attempt = 1; attempt <= retries; attempt++) {
            try {
                rateLimiter.acquire();
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofMillis(timeoutMs))
                        .header("User-Agent", userAgent)
                        .header("email", email)
                        .header("Accept", "application/json")
                        .GET()
                        .build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() >= 400) {
                    throw new IOException("HTTP " + response.statusCode() + " for " + url);
                }
                return mapper.readTree(response.body());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while requesting " + url, ex);
            } catch (IOException ex) {
                lastException = ex;
                if (attempt < retries) {
                    stats.incrementNetworkRetries();
                    LOGGER.warn("OpenLibrary retry {}/{} for {}", attempt, retries, url);
                    sleepSilently(200L * attempt);
                }
            }
        }
        throw lastException == null ? new IOException("Unknown error for URL: " + url) : lastException;
    }

    private void sleepSilently(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
