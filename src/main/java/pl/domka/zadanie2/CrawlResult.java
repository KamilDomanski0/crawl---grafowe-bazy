package pl.domka.zadanie2;

import java.util.List;

public record CrawlResult(List<BookRecord> books, CrawlStats stats) {
}

