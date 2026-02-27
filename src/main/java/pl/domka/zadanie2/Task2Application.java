package pl.domka.zadanie2;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class Task2Application {
    private static final Logger LOGGER = LoggerFactory.getLogger(Task2Application.class);

    public static void main(String[] args) {
        AppConfig config = AppConfig.fromArgs(args);
        LOGGER.info("Start variant={} seed={} maxPages={} maxRecords={}",
                config.variant(), config.seedUrl(), config.maxPages(), config.maxRecords());

        if (config.variant() == DataVariant.A) {
            runVariantA(config);
        } else {
            runVariantB(config);
        }
    }

    private static void runVariantB(AppConfig config) {
        BookCrawler crawler = new BookCrawler(config);
        CrawlResult crawlResult = crawler.crawl();
        List<BookRecord> books = crawlResult.books();
        CrawlStats stats = crawlResult.stats();

        LOGGER.info("Crawl B done. records={}, duplicates={}, retries={}, failures={}",
                books.size(), stats.duplicates(), stats.networkRetries(), stats.detailFailed());

        if (books.size() < 50) {
            LOGGER.warn("Pobrano mniej niz 50 rekordow: {}", books.size());
        }
        Map<String, List<Map<String, Object>>> queryResults = new LinkedHashMap<>();
        try (Neo4jService neo4j = new Neo4jService(config)) {
            if (neo4j.verifyConnectivity()) {
                neo4j.createConstraints();
                neo4j.importBooks(books);
                queryResults = neo4j.runRequiredQueries(config);
                queryResults.forEach(ConsoleTablePrinter::print);
            } else {
                LOGGER.warn("Pomijam Neo4j (brak polaczenia).");
            }
        } catch (Exception ex) {
            LOGGER.error("Blad Neo4j: {}", ex.getMessage());
        }

        List<Map<String, Object>> analysisRows = pickAnalysisRows(queryResults, books);
        PdfReportGenerator pdfGenerator = new PdfReportGenerator();
        try {
            Path output = config.outputPdf();
            pdfGenerator.generate(output, config, crawlResult, analysisRows);
            LOGGER.info("Raport PDF gotowy: {}", output.toAbsolutePath());
        } catch (IOException ex) {
            LOGGER.error("Nie udalo sie wygenerowac PDF: {}", ex.getMessage());
        }
    }

    private static void runVariantA(AppConfig config) {
        AccommodationCrawler crawler = new AccommodationCrawler(config);
        AccommodationCrawlResult crawlResult = crawler.crawl();
        List<AccommodationRecord> hotels = crawlResult.accommodations();
        CrawlStats stats = crawlResult.stats();

        LOGGER.info("Crawl A done. records={}, duplicates={}, retries={}, failures={}",
                hotels.size(), stats.duplicates(), stats.networkRetries(), stats.detailFailed());

        if (hotels.size() < 50) {
            LOGGER.warn("Pobrano mniej niz 50 rekordow: {}", hotels.size());
        }

        Map<String, List<Map<String, Object>>> queryResults = new LinkedHashMap<>();
        try (Neo4jService neo4j = new Neo4jService(config)) {
            if (neo4j.verifyConnectivity()) {
                neo4j.createAccommodationConstraints();
                neo4j.importAccommodations(hotels);
                queryResults = neo4j.runAccommodationQueries(config);
                queryResults.forEach(ConsoleTablePrinter::print);
            } else {
                LOGGER.warn("Pomijam Neo4j (brak polaczenia).");
            }
        } catch (Exception ex) {
            LOGGER.error("Blad Neo4j: {}", ex.getMessage());
        }

        List<Map<String, Object>> analysisRows = pickAccommodationAnalysisRows(queryResults, hotels);
        PdfReportGenerator pdfGenerator = new PdfReportGenerator();
        try {
            Path output = config.outputPdf();
            pdfGenerator.generateAccommodation(output, config, crawlResult, analysisRows);
            LOGGER.info("Raport PDF gotowy: {}", output.toAbsolutePath());
        } catch (IOException ex) {
            LOGGER.error("Nie udalo sie wygenerowac PDF: {}", ex.getMessage());
        }
    }

    private static List<Map<String, Object>> pickAnalysisRows(
            Map<String, List<Map<String, Object>>> queryResults,
            List<BookRecord> books
    ) {
        if (!queryResults.isEmpty()) {
            return queryResults.values().iterator().next();
        }

        List<Map<String, Object>> fallback = new ArrayList<>();
        books.stream()
                .sorted((a, b) -> Integer.compare(
                        b.editionCount() == null ? -1 : b.editionCount(),
                        a.editionCount() == null ? -1 : a.editionCount()
                ))
                .limit(10)
                .forEach(book -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("title", book.title());
                    row.put("author", book.author());
                    row.put("year", book.year());
                    row.put("editionCount", book.editionCount());
                    row.put("ratingAverage", book.ratingAverage());
                    fallback.add(row);
                });
        return fallback;
    }

    private static List<Map<String, Object>> pickAccommodationAnalysisRows(
            Map<String, List<Map<String, Object>>> queryResults,
            List<AccommodationRecord> hotels
    ) {
        if (!queryResults.isEmpty()) {
            return queryResults.values().iterator().next();
        }

        List<Map<String, Object>> fallback = new ArrayList<>();
        hotels.stream()
                .sorted((a, b) -> a.price().compareTo(b.price()))
                .limit(10)
                .forEach(hotel -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("hotel", hotel.name());
                    row.put("city", hotel.city());
                    row.put("price", hotel.price());
                    row.put("rating", hotel.rating());
                    fallback.add(row);
                });
        return fallback;
    }
}
