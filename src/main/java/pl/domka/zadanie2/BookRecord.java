package pl.domka.zadanie2;

import java.time.Instant;

public record BookRecord(
        String id,
        String title,
        String author,
        Integer year,
        String isbn,
        String publisher,
        String url,
        Integer editionCount,
        Double ratingAverage,
        Instant scrapedAt
) {
}
