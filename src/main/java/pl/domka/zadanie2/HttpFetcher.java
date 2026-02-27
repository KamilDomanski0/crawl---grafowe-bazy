package pl.domka.zadanie2;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

public class HttpFetcher {
    private static final Logger LOGGER = LoggerFactory.getLogger(HttpFetcher.class);
    private static final String USER_AGENT = "Mozilla/5.0 (compatible; Zadanie2Crawler/1.0)";

    private final int timeoutMs;
    private final int retries;
    private final CrawlStats stats;
    private final SimpleRateLimiter rateLimiter;

    public HttpFetcher(int timeoutMs, int retries, CrawlStats stats, SimpleRateLimiter rateLimiter) {
        this.timeoutMs = timeoutMs;
        this.retries = retries;
        this.stats = stats;
        this.rateLimiter = rateLimiter;
    }

    public Document getDocument(String url) throws IOException {
        return Jsoup.parse(getBody(url), url);
    }

    public String getBody(String url) throws IOException {
        IOException lastException = null;
        for (int attempt = 1; attempt <= retries; attempt++) {
            try {
                rateLimiter.acquire();
                return Jsoup.connect(url)
                        .userAgent(USER_AGENT)
                        .timeout(timeoutMs)
                        .ignoreContentType(true)
                        .execute()
                        .body();
            } catch (IOException ex) {
                lastException = ex;
                if (attempt < retries) {
                    stats.incrementNetworkRetries();
                    LOGGER.warn("Retry {}/{} for {}", attempt, retries, url);
                    sleepSilently(200L * attempt);
                }
            }
        }
        throw lastException == null ? new IOException("Unknown network error for URL: " + url) : lastException;
    }

    private void sleepSilently(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
