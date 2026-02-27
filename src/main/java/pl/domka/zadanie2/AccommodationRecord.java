package pl.domka.zadanie2;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record AccommodationRecord(
        String id,
        String name,
        String city,
        String country,
        BigDecimal price,
        double rating,
        int reviews,
        String url,
        String type,
        List<String> amenities,
        Instant scrapedAt
) {
}

