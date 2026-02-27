package pl.domka.zadanie2;

import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Query;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.neo4j.driver.Values;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class Neo4jService implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(Neo4jService.class);
    private static final int BATCH_SIZE = 100;

    private final Driver driver;

    public Neo4jService(AppConfig config) {
        this.driver = GraphDatabase.driver(config.neo4jUri(), AuthTokens.basic(config.neo4jUser(), config.neo4jPassword()));
    }

    public boolean verifyConnectivity() {
        try {
            driver.verifyConnectivity();
            return true;
        } catch (Exception ex) {
            LOGGER.warn("Neo4j unavailable: {}", ex.getMessage());
            return false;
        }
    }

    public void createConstraints() {
        try (Session session = driver.session()) {
            session.run("CREATE CONSTRAINT book_url_unique IF NOT EXISTS FOR (b:Book) REQUIRE b.url IS UNIQUE").consume();
            session.run("CREATE CONSTRAINT author_name_unique IF NOT EXISTS FOR (a:Author) REQUIRE a.name IS UNIQUE").consume();
            session.run("CREATE CONSTRAINT publisher_name_unique IF NOT EXISTS FOR (p:Publisher) REQUIRE p.name IS UNIQUE").consume();
        }
    }

    public void createAccommodationConstraints() {
        try (Session session = driver.session()) {
            session.run("CREATE CONSTRAINT hotel_id_unique IF NOT EXISTS FOR (h:Hotel) REQUIRE h.id IS UNIQUE").consume();
            session.run("CREATE CONSTRAINT city_name_unique IF NOT EXISTS FOR (c:City) REQUIRE c.name IS UNIQUE").consume();
            session.run("CREATE CONSTRAINT country_name_unique IF NOT EXISTS FOR (c:Country) REQUIRE c.name IS UNIQUE").consume();
            session.run("CREATE CONSTRAINT hotel_type_name_unique IF NOT EXISTS FOR (t:HotelType) REQUIRE t.name IS UNIQUE").consume();
            session.run("CREATE CONSTRAINT amenity_name_unique IF NOT EXISTS FOR (a:Amenity) REQUIRE a.name IS UNIQUE").consume();
        }
    }

    public void importBooks(List<BookRecord> books) {
        if (books.isEmpty()) {
            return;
        }

        try (Session session = driver.session()) {
            for (int start = 0; start < books.size(); start += BATCH_SIZE) {
                int end = Math.min(start + BATCH_SIZE, books.size());
                List<BookRecord> batch = books.subList(start, end);
                session.executeWrite(tx -> {
                    runInsertBatch(tx, batch);
                    return null;
                });
            }
        }
    }

    public void importAccommodations(List<AccommodationRecord> hotels) {
        if (hotels.isEmpty()) {
            return;
        }
        try (Session session = driver.session()) {
            for (int start = 0; start < hotels.size(); start += BATCH_SIZE) {
                int end = Math.min(start + BATCH_SIZE, hotels.size());
                List<AccommodationRecord> batch = hotels.subList(start, end);
                session.executeWrite(tx -> {
                    runInsertAccommodationBatch(tx, batch);
                    return null;
                });
            }
        }
    }

    private void runInsertBatch(TransactionContext tx, List<BookRecord> batch) {
        List<Map<String, Object>> rows = new ArrayList<>(batch.size());
        for (BookRecord b : batch) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", b.id());
            row.put("title", safeText(b.title(), b.id()));
            row.put("author", nullableText(b.author()));
            row.put("year", b.year());
            row.put("isbn", nullableText(b.isbn()));
            row.put("publisher", nullableText(b.publisher()));
            row.put("url", b.url());
            row.put("editionCount", b.editionCount());
            row.put("ratingAverage", b.ratingAverage());
            row.put("scrapedAt", b.scrapedAt().toString());
            rows.add(row);
        }

        String cypher = """
                UNWIND $rows AS row
                MERGE (b:Book {url: row.url})
                SET b.id = row.id,
                    b.title = row.title,
                    b.year = row.year,
                    b.isbn = row.isbn,
                    b.editionCount = row.editionCount,
                    b.ratingAverage = row.ratingAverage,
                    b.scrapedAt = row.scrapedAt
                REMOVE b.price, b.rating, b.category, b.availability, b.author, b.publisher
                WITH b, row
                OPTIONAL MATCH (:Author)-[oldWrote:WROTE]->(b)
                DELETE oldWrote
                WITH b, row
                OPTIONAL MATCH (b)-[oldPublishedBy:PUBLISHED_BY]->(:Publisher)
                DELETE oldPublishedBy
                WITH b, row
                OPTIONAL MATCH (b)-[oldInCategory:IN_CATEGORY]->()
                DELETE oldInCategory
                WITH b, row
                FOREACH (_ IN CASE WHEN row.author IS NULL THEN [] ELSE [1] END |
                    MERGE (a:Author {name: row.author})
                    MERGE (a)-[:WROTE]->(b)
                )
                FOREACH (_ IN CASE WHEN row.publisher IS NULL THEN [] ELSE [1] END |
                    MERGE (p:Publisher {name: row.publisher})
                    MERGE (b)-[:PUBLISHED_BY]->(p)
                )
                """;
        tx.run(cypher, Values.parameters("rows", rows)).consume();
    }

    private void runInsertAccommodationBatch(TransactionContext tx, List<AccommodationRecord> batch) {
        List<Map<String, Object>> rows = new ArrayList<>(batch.size());
        for (AccommodationRecord h : batch) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", h.id());
            row.put("name", h.name());
            row.put("city", h.city());
            row.put("country", h.country());
            row.put("price", h.price() == null ? 0.0d : h.price().doubleValue());
            row.put("rating", h.rating());
            row.put("reviews", h.reviews());
            row.put("url", h.url());
            row.put("type", h.type());
            row.put("amenities", h.amenities() == null ? List.of() : h.amenities());
            row.put("scrapedAt", h.scrapedAt().toString());
            rows.add(row);
        }

        String cypher = """
                UNWIND $rows AS row
                MERGE (h:Hotel {id: row.id})
                SET h.name = row.name,
                    h.price = row.price,
                    h.rating = row.rating,
                    h.reviews = row.reviews,
                    h.url = row.url,
                    h.type = row.type,
                    h.scrapedAt = row.scrapedAt
                WITH h, row
                OPTIONAL MATCH (h)-[oldLoc:LOCATED_IN]->(:City)
                DELETE oldLoc
                WITH h, row
                OPTIONAL MATCH (h)-[oldType:HAS_TYPE]->(:HotelType)
                DELETE oldType
                WITH h, row
                OPTIONAL MATCH (h)-[oldAmenity:HAS_AMENITY]->(:Amenity)
                DELETE oldAmenity
                WITH h, row
                MERGE (city:City {name: row.city})
                MERGE (country:Country {name: row.country})
                MERGE (city)-[:IN_COUNTRY]->(country)
                MERGE (h)-[:LOCATED_IN]->(city)
                MERGE (type:HotelType {name: row.type})
                MERGE (h)-[:HAS_TYPE]->(type)
                FOREACH (amenityName IN row.amenities |
                    MERGE (amenity:Amenity {name: amenityName})
                    MERGE (h)-[:HAS_AMENITY]->(amenity)
                )
                """;
        tx.run(cypher, Values.parameters("rows", rows)).consume();
    }

    public Map<String, List<Map<String, Object>>> runRequiredQueries(AppConfig config) {
        Map<String, List<Map<String, Object>>> results = new LinkedHashMap<>();
        try (Session session = driver.session()) {
            results.put(
                    "Q1 filtr numeryczny (wydania >= prog)",
                    run(session, """
                            MATCH (b:Book)
                            WHERE b.editionCount IS NOT NULL AND b.editionCount >= $threshold
                            OPTIONAL MATCH (a:Author)-[:WROTE]->(b)
                            RETURN b.title AS title,
                                   coalesce(a.name, '') AS author,
                                   b.editionCount AS editionCount
                            ORDER BY b.editionCount DESC
                            LIMIT 10
                            """, Map.of("threshold", config.editionThreshold()))
            );

            results.put(
                    "Q2 rok >= prog",
                    run(session, """
                            MATCH (b:Book)
                            WHERE b.year IS NOT NULL AND b.year >= $yearThreshold AND b.editionCount IS NOT NULL
                            OPTIONAL MATCH (a:Author)-[:WROTE]->(b)
                            RETURN b.title AS title,
                                   coalesce(a.name, '') AS author,
                                   b.year AS year,
                                   b.editionCount AS editionCount
                            ORDER BY b.year DESC, b.editionCount DESC
                            LIMIT 10
                            """, Map.of("yearThreshold", config.yearThreshold()))
            );

            results.put(
                    "Q3 top wg ocen",
                    run(session, """
                            MATCH (b:Book)
                            WHERE b.editionCount IS NOT NULL
                            OPTIONAL MATCH (a:Author)-[:WROTE]->(b)
                            RETURN b.title AS title,
                                   coalesce(a.name, '') AS author,
                                   b.ratingAverage AS ratingAverage,
                                   b.editionCount AS editionCount
                            ORDER BY b.ratingAverage DESC, b.editionCount DESC
                            LIMIT 10
                            """, Map.of())
            );

            results.put(
                    "Q4 agregacja wydań per autor",
                    run(session, """
                            MATCH (a:Author)-[:WROTE]->(b:Book)
                            WHERE b.editionCount IS NOT NULL
                            WITH a.name AS author,
                                 count(b) AS books,
                                 min(b.editionCount) AS minEditions,
                                 avg(toFloat(b.editionCount)) AS avgEditions,
                                 max(b.editionCount) AS maxEditions
                            RETURN author, books, minEditions,
                                   round(avgEditions * 100) / 100.0 AS avgEditions,
                                   maxEditions
                            ORDER BY books DESC, avgEditions DESC
                            LIMIT 10
                            """, Map.of())
            );

            results.put(
                    "Q5 relacyjne (autor-book-wydawca)",
                    run(session, """
                            MATCH (a:Author)-[:WROTE]->(b:Book)-[:PUBLISHED_BY]->(p:Publisher)
                            WHERE b.editionCount IS NOT NULL
                            RETURN b.title AS title,
                                   a.name AS author,
                                   p.name AS publisher,
                                   b.editionCount AS editionCount
                            ORDER BY b.editionCount DESC
                            LIMIT 10
                            """, Map.of())
            );
        }
        return results;
    }

    public Map<String, List<Map<String, Object>>> runAccommodationQueries(AppConfig config) {
        Map<String, List<Map<String, Object>>> results = new LinkedHashMap<>();
        try (Session session = driver.session()) {
            results.put(
                    "Q1 cena < prog",
                    run(session, """
                            MATCH (h:Hotel)-[:LOCATED_IN]->(c:City)
                            WHERE h.price < $priceThreshold
                            RETURN h.name AS hotel, c.name AS city, h.price AS price, h.rating AS rating
                            ORDER BY h.price ASC
                            LIMIT 10
                            """, Map.of("priceThreshold", config.priceThreshold()))
            );

            results.put(
                    "Q2 filtr po dacie scrape",
                    run(session, """
                            MATCH (h:Hotel)
                            WHERE datetime(h.scrapedAt) >= datetime() - duration({days: 1})
                            RETURN h.name AS hotel, h.scrapedAt AS scrapedAt, h.price AS price
                            ORDER BY h.scrapedAt DESC
                            LIMIT 10
                            """, Map.of())
            );

            results.put(
                    "Q3 top ocen",
                    run(session, """
                            MATCH (h:Hotel)-[:LOCATED_IN]->(c:City)
                            RETURN h.name AS hotel, c.name AS city, h.rating AS rating, h.reviews AS reviews, h.price AS price
                            ORDER BY h.rating DESC, h.reviews DESC
                            LIMIT 10
                            """, Map.of())
            );

            results.put(
                    "Q4 agregacja per miasto",
                    run(session, """
                            MATCH (h:Hotel)-[:LOCATED_IN]->(c:City)
                            WITH c.name AS city,
                                 count(h) AS hotels,
                                 min(h.price) AS minPrice,
                                 avg(h.price) AS avgPrice,
                                 max(h.price) AS maxPrice
                            RETURN city, hotels,
                                   round(minPrice * 100) / 100.0 AS minPrice,
                                   round(avgPrice * 100) / 100.0 AS avgPrice,
                                   round(maxPrice * 100) / 100.0 AS maxPrice
                            ORDER BY hotels DESC, avgPrice ASC
                            LIMIT 10
                            """, Map.of())
            );

            results.put(
                    "Q5 relacyjne (udogodnienie + kraj)",
                    run(session, """
                            MATCH (h:Hotel)-[:HAS_AMENITY]->(a:Amenity),
                                  (h)-[:LOCATED_IN]->(city:City)-[:IN_COUNTRY]->(country:Country)
                            WHERE a.name = $amenity AND country.name = $country
                            RETURN h.name AS hotel, city.name AS city, country.name AS country, a.name AS amenity, h.price AS price
                            ORDER BY h.price ASC
                            LIMIT 10
                            """, Map.of("amenity", config.relationalAmenity(), "country", config.relationalCountry()))
            );
        }
        return results;
    }

    private List<Map<String, Object>> run(Session session, String query, Map<String, Object> params) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Query q = params == null || params.isEmpty() ? new Query(query) : new Query(query, params);
        for (Record record : session.run(q).list()) {
            Map<String, Object> row = new LinkedHashMap<>();
            for (String key : record.keys()) {
                row.put(key, record.get(key).asObject());
            }
            rows.add(row);
        }
        return rows;
    }

    @Override
    public void close() {
        driver.close();
    }

    private String safeText(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String trimmed = value.trim();
        return trimmed.isBlank() ? fallback : trimmed;
    }

    private String nullableText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isBlank() ? null : trimmed;
    }
}
