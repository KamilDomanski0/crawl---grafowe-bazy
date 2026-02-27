package pl.domka.zadanie2;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public class CrawlStats {
    private final Instant startedAt = Instant.now();
    private Instant finishedAt;

    private final AtomicInteger listPages = new AtomicInteger();
    private final AtomicInteger listItems = new AtomicInteger();
    private final AtomicInteger detailFetched = new AtomicInteger();
    private final AtomicInteger detailFailed = new AtomicInteger();
    private final AtomicInteger duplicates = new AtomicInteger();
    private final AtomicInteger networkRetries = new AtomicInteger();

    public void incrementListPages() {
        listPages.incrementAndGet();
    }

    public void incrementListItems() {
        listItems.incrementAndGet();
    }

    public void incrementDetailFetched() {
        detailFetched.incrementAndGet();
    }

    public void incrementDetailFailed() {
        detailFailed.incrementAndGet();
    }

    public void incrementDuplicates() {
        duplicates.incrementAndGet();
    }

    public void incrementNetworkRetries() {
        networkRetries.incrementAndGet();
    }

    public int listPages() {
        return listPages.get();
    }

    public int listItems() {
        return listItems.get();
    }

    public int detailFetched() {
        return detailFetched.get();
    }

    public int detailFailed() {
        return detailFailed.get();
    }

    public int duplicates() {
        return duplicates.get();
    }

    public int networkRetries() {
        return networkRetries.get();
    }

    public void finish() {
        this.finishedAt = Instant.now();
    }

    public Duration duration() {
        return Duration.between(startedAt, finishedAt == null ? Instant.now() : finishedAt);
    }

    public Integer minEditionCount(List<BookRecord> books) {
        Integer min = null;
        for (BookRecord book : books) {
            if (book.editionCount() == null) {
                continue;
            }
            if (min == null || book.editionCount() < min) {
                min = book.editionCount();
            }
        }
        return min;
    }

    public Integer maxEditionCount(List<BookRecord> books) {
        Integer max = null;
        for (BookRecord book : books) {
            if (book.editionCount() == null) {
                continue;
            }
            if (max == null || book.editionCount() > max) {
                max = book.editionCount();
            }
        }
        return max;
    }

    public Double avgEditionCount(List<BookRecord> books) {
        long sum = 0L;
        int count = 0;
        for (BookRecord book : books) {
            if (book.editionCount() != null) {
                sum += book.editionCount();
                count++;
            }
        }
        if (count == 0) {
            return null;
        }
        return ((double) sum) / count;
    }

    public Map<String, Integer> topAuthors(List<BookRecord> books, int limit) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (BookRecord book : books) {
            String author = safe(book.author());
            if (author == null) {
                continue;
            }
            counts.merge(author, 1, Integer::sum);
        }
        Map<String, Integer> out = new LinkedHashMap<>();
        counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(limit)
                .forEach(entry -> out.put(entry.getKey(), entry.getValue()));
        return out;
    }

    private String safe(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isBlank() ? null : trimmed;
    }
}
