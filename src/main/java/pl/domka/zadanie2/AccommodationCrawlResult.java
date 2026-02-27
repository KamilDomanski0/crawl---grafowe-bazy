package pl.domka.zadanie2;

import java.util.List;

public record AccommodationCrawlResult(List<AccommodationRecord> accommodations, CrawlStats stats) {
}

