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

public class OpenLibraryEnricher {
    private static final Logger LOGGER = LoggerFactory.getLogger(OpenLibraryEnricher.class);

    private final HttpClient client;
    private final ObjectMapper objectMapper;
    private final int timeoutMs;
    private final int retries;
    private final SimpleRateLimiter rateLimiter;

    public OpenLibraryEnricher(int timeoutMs, int retries, SimpleRateLimiter rateLimiter) {
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .build();
        this.objectMapper = new ObjectMapper();
        this.timeoutMs = timeoutMs;
        this.retries = retries;
        this.rateLimiter = rateLimiter;
    }

    public BookMetadata enrich(String title) {
        if (title == null || title.isBlank()) {
            return BookMetadata.unknown();
        }

        String encoded = URLEncoder.encode(title, StandardCharsets.UTF_8);
        String url = "https://openlibrary.org/search.json?title=" + encoded + "&limit=1";
        IOException lastException = null;

        for (int attempt = 1; attempt <= retries; attempt++) {
            try {
                rateLimiter.acquire();
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofMillis(timeoutMs))
                        .header("User-Agent", "Zadanie2Crawler/1.0")
                        .GET()
                        .build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 400) {
                    throw new IOException("HTTP " + response.statusCode() + " from OpenLibrary");
                }
                return parseResponse(response.body());
            } catch (IOException ex) {
                lastException = ex;
                if (attempt < retries) {
                    sleepSilently(150L * attempt);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return BookMetadata.unknown();
            }
        }

        if (lastException != null) {
            LOGGER.debug("OpenLibrary enrichment failed for '{}' : {}", title, lastException.getMessage());
        }
        return BookMetadata.unknown();
    }

    private BookMetadata parseResponse(String body) throws IOException {
        JsonNode root = objectMapper.readTree(body);
        JsonNode docs = root.path("docs");
        if (!docs.isArray() || docs.isEmpty()) {
            return BookMetadata.unknown();
        }
        JsonNode first = docs.get(0);

        String author = first.path("author_name").isArray() && !first.path("author_name").isEmpty()
                ? first.path("author_name").get(0).asText(null)
                : null;
        String publisher = first.path("publisher").isArray() && !first.path("publisher").isEmpty()
                ? first.path("publisher").get(0).asText(null)
                : null;
        String isbn = first.path("isbn").isArray() && !first.path("isbn").isEmpty()
                ? first.path("isbn").get(0).asText(null)
                : null;
        Integer year = first.path("first_publish_year").isInt() ? first.path("first_publish_year").asInt() : null;

        return new BookMetadata(
                sanitize(author, "Unknown"),
                sanitize(publisher, "Unknown Publisher"),
                sanitize(isbn, "N/A"),
                year
        );
    }

    private String sanitize(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value;
    }

    private void sleepSilently(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    public record BookMetadata(String author, String publisher, String isbn, Integer year) {
        public static BookMetadata unknown() {
            return new BookMetadata("Unknown", "Unknown Publisher", "N/A", null);
        }
    }
}

