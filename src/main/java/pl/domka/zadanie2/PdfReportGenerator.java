package pl.domka.zadanie2;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class PdfReportGenerator {
    private static final Logger LOGGER = LoggerFactory.getLogger(PdfReportGenerator.class);
    private static final DecimalFormat TWO_DECIMALS = new DecimalFormat("0.00");

    public void generate(
            Path outputPath,
            AppConfig config,
            CrawlResult crawlResult,
            List<Map<String, Object>> analysisQueryRows
    ) throws IOException {
        Files.createDirectories(outputPath.toAbsolutePath().getParent());

        Document document = new Document(PageSize.A4, 36, 36, 42, 42);
        try {
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            addTitlePage(document, config);
            addSummary(document, crawlResult);
            addBooksTable(document, crawlResult.books());
            addAnalysisResult(document, analysisQueryRows);
        } catch (DocumentException ex) {
            throw new IOException("Cannot generate PDF", ex);
        } finally {
            document.close();
        }

        LOGGER.info("PDF report saved: {}", outputPath.toAbsolutePath());
    }

    public void generateAccommodation(
            Path outputPath,
            AppConfig config,
            AccommodationCrawlResult crawlResult,
            List<Map<String, Object>> analysisQueryRows
    ) throws IOException {
        Files.createDirectories(outputPath.toAbsolutePath().getParent());

        Document document = new Document(PageSize.A4, 36, 36, 42, 42);
        try {
            PdfWriter.getInstance(document, new FileOutputStream(outputPath.toFile()));
            document.open();

            addTitlePage(document, config);
            addAccommodationSummary(document, crawlResult);
            addAccommodationTable(document, crawlResult.accommodations());
            addAnalysisResult(document, analysisQueryRows);
        } catch (DocumentException ex) {
            throw new IOException("Cannot generate PDF", ex);
        } finally {
            document.close();
        }

        LOGGER.info("PDF report saved: {}", outputPath.toAbsolutePath());
    }

    private void addTitlePage(Document doc, AppConfig config) throws DocumentException {
        Font h1 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20);
        Font normal = FontFactory.getFont(FontFactory.HELVETICA, 11);
        doc.add(new Paragraph("Zadanie 2 - crawler + Neo4j + analiza Cypher", h1));
        doc.add(new Paragraph(" "));
        doc.add(new Paragraph("Autor: " + System.getProperty("user.name"), normal));
        doc.add(new Paragraph("Data: " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), normal));
        doc.add(new Paragraph("Seed URL: " + config.seedUrl(), normal));
        doc.add(new Paragraph("Max pages: " + config.maxPages(), normal));
        doc.add(new Paragraph("Max records: " + config.maxRecords(), normal));
        doc.add(new Paragraph("Rate limit [ms]: " + config.rateLimitMs(), normal));
        doc.newPage();
    }

    private void addSummary(Document doc, CrawlResult result) throws DocumentException {
        CrawlStats stats = result.stats();
        List<BookRecord> books = result.books();
        Font h2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14);
        Font normal = FontFactory.getFont(FontFactory.HELVETICA, 11);
        doc.add(new Paragraph("Podsumowanie", h2));
        doc.add(new Paragraph("Pobrane rekordy: " + books.size(), normal));
        doc.add(new Paragraph("Duplikaty: " + stats.duplicates(), normal));
        doc.add(new Paragraph("Bledy szczegolow: " + stats.detailFailed(), normal));
        doc.add(new Paragraph("Retry sieciowe: " + stats.networkRetries(), normal));
        doc.add(new Paragraph("Czas wykonania [s]: " + stats.duration().toSeconds(), normal));

        Integer minEditions = stats.minEditionCount(books);
        Double avgEditions = stats.avgEditionCount(books);
        Integer maxEditions = stats.maxEditionCount(books);
        doc.add(new Paragraph(
                "Min/Avg/Max liczby wydań: "
                        + safe(minEditions)
                        + " / "
                        + (avgEditions == null ? "-" : TWO_DECIMALS.format(avgEditions))
                        + " / "
                        + safe(maxEditions),
                normal
        ));

        doc.add(new Paragraph("Top 5 autorow:", normal));
        List<Map.Entry<String, Integer>> topAuthors = new ArrayList<>(stats.topAuthors(books, 5).entrySet());
        topAuthors.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
        if (topAuthors.isEmpty()) {
            doc.add(new Paragraph("- brak danych", normal));
        } else {
            for (Map.Entry<String, Integer> entry : topAuthors) {
                doc.add(new Paragraph("- " + entry.getKey() + ": " + entry.getValue(), normal));
            }
        }
        doc.add(new Paragraph(" "));
    }

    private void addBooksTable(Document doc, List<BookRecord> books) throws DocumentException {
        Font h2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14);
        Font normal = FontFactory.getFont(FontFactory.HELVETICA, 9);
        doc.add(new Paragraph("Top 20 rekordow", h2));
        PdfPTable table = new PdfPTable(new float[]{4.8f, 1.2f, 1.3f, 1.3f});
        table.setWidthPercentage(100f);
        addHeader(table, "Tytul");
        addHeader(table, "Rok");
        addHeader(table, "Wydania");
        addHeader(table, "Srednia ocena");

        books.stream()
                .sorted((a, b) -> Integer.compare(
                        b.editionCount() == null ? -1 : b.editionCount(),
                        a.editionCount() == null ? -1 : a.editionCount()
                ))
                .limit(20)
                .forEach(book -> {
                    table.addCell(cell(book.title(), normal));
                    table.addCell(cell(book.year() == null ? "" : book.year().toString(), normal));
                    table.addCell(cell(book.editionCount() == null ? "" : book.editionCount().toString(), normal));
                    table.addCell(cell(book.ratingAverage() == null ? "" : TWO_DECIMALS.format(book.ratingAverage()), normal));
                });
        doc.add(table);
        doc.add(new Paragraph(" "));
    }

    private void addAccommodationSummary(Document doc, AccommodationCrawlResult result) throws DocumentException {
        CrawlStats stats = result.stats();
        List<AccommodationRecord> hotels = result.accommodations();
        Font h2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14);
        Font normal = FontFactory.getFont(FontFactory.HELVETICA, 11);
        doc.add(new Paragraph("Podsumowanie", h2));
        doc.add(new Paragraph("Pobrane rekordy: " + hotels.size(), normal));
        doc.add(new Paragraph("Duplikaty: " + stats.duplicates(), normal));
        doc.add(new Paragraph("Bledy szczegolow: " + stats.detailFailed(), normal));
        doc.add(new Paragraph("Retry sieciowe: " + stats.networkRetries(), normal));
        doc.add(new Paragraph("Czas wykonania [s]: " + stats.duration().toSeconds(), normal));

        BigDecimal minPrice = priceStats(hotels).min();
        BigDecimal avgPrice = priceStats(hotels).avg();
        BigDecimal maxPrice = priceStats(hotels).max();
        doc.add(new Paragraph("Min/Avg/Max ceny: " + minPrice + " / " + avgPrice + " / " + maxPrice, normal));

        doc.add(new Paragraph("Top 5 lokalizacji:", normal));
        Map<String, Integer> topLocations = topLocations(hotels, 5);
        for (Map.Entry<String, Integer> entry : topLocations.entrySet()) {
            doc.add(new Paragraph("- " + entry.getKey() + ": " + entry.getValue(), normal));
        }
        doc.add(new Paragraph(" "));
    }

    private void addAccommodationTable(Document doc, List<AccommodationRecord> hotels) throws DocumentException {
        Font h2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14);
        Font normal = FontFactory.getFont(FontFactory.HELVETICA, 9);
        doc.add(new Paragraph("Top 20 rekordow", h2));
        PdfPTable table = new PdfPTable(new float[]{3.3f, 1.6f, 1.1f, 1.0f, 1.0f, 1.5f});
        table.setWidthPercentage(100f);
        addHeader(table, "Obiekt");
        addHeader(table, "Miasto");
        addHeader(table, "Cena");
        addHeader(table, "Ocena");
        addHeader(table, "Opinie");
        addHeader(table, "Typ");

        hotels.stream()
                .sorted(Comparator.comparing(AccommodationRecord::price))
                .limit(20)
                .forEach(hotel -> {
                    table.addCell(cell(hotel.name(), normal));
                    table.addCell(cell(hotel.city(), normal));
                    table.addCell(cell(hotel.price() == null ? "" : hotel.price().toString(), normal));
                    table.addCell(cell(String.valueOf(hotel.rating()), normal));
                    table.addCell(cell(String.valueOf(hotel.reviews()), normal));
                    table.addCell(cell(hotel.type(), normal));
                });
        doc.add(table);
        doc.add(new Paragraph(" "));
    }

    private void addAnalysisResult(Document doc, List<Map<String, Object>> rows) throws DocumentException {
        Font h2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14);
        Font normal = FontFactory.getFont(FontFactory.HELVETICA, 9);
        doc.add(new Paragraph("Wynik analizy (query Cypher)", h2));
        if (rows == null || rows.isEmpty()) {
            doc.add(new Paragraph("Brak wynikow zapytania.", normal));
            return;
        }

        List<String> headers = rows.get(0).keySet().stream()
                .filter(h -> !h.equalsIgnoreCase("price"))
                .filter(h -> !columnIsAlwaysUnknown(rows, h))
                .toList();
        if (headers.isEmpty()) {
            headers = new ArrayList<>(rows.get(0).keySet());
        }
        final List<String> finalHeaders = headers;
        PdfPTable table = new PdfPTable(finalHeaders.size());
        table.setWidthPercentage(100f);
        for (String header : finalHeaders) {
            addHeader(table, header);
        }
        rows.stream().limit(10).forEach(row -> {
            for (String header : finalHeaders) {
                Object value = row.get(header);
                table.addCell(cell(value == null ? "" : String.valueOf(value), normal));
            }
        });
        doc.add(table);
    }

    private void addHeader(PdfPTable table, String text) {
        Font bold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9);
        PdfPCell cell = new PdfPCell(new Phrase(text, bold));
        cell.setHorizontalAlignment(Element.ALIGN_CENTER);
        table.addCell(cell);
    }

    private PdfPCell cell(String text, Font font) {
        return new PdfPCell(new Phrase(text == null ? "" : text, font));
    }

    private boolean columnIsAlwaysUnknown(List<Map<String, Object>> rows, String header) {
        for (Map<String, Object> row : rows) {
            Object raw = row.get(header);
            if (raw == null) {
                continue;
            }
            String value = String.valueOf(raw).trim();
            if (!value.isEmpty() && !value.equalsIgnoreCase("unknown")) {
                return false;
            }
        }
        return true;
    }

    private PriceSummary priceStats(List<AccommodationRecord> hotels) {
        BigDecimal min = BigDecimal.ZERO;
        BigDecimal max = BigDecimal.ZERO;
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        for (AccommodationRecord hotel : hotels) {
            if (hotel.price() == null) {
                continue;
            }
            if (count == 0) {
                min = hotel.price();
                max = hotel.price();
            } else {
                min = min.min(hotel.price());
                max = max.max(hotel.price());
            }
            sum = sum.add(hotel.price());
            count++;
        }
        if (count == 0) {
            return new PriceSummary(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
        BigDecimal avg = sum.divide(BigDecimal.valueOf(count), 2, java.math.RoundingMode.HALF_UP);
        return new PriceSummary(min, avg, max);
    }

    private Map<String, Integer> topLocations(List<AccommodationRecord> hotels, int limit) {
        Map<String, Integer> counters = new java.util.HashMap<>();
        for (AccommodationRecord hotel : hotels) {
            String key = (hotel.city() == null || hotel.city().isBlank()) ? "Unknown" : hotel.city();
            counters.merge(key, 1, Integer::sum);
        }
        Map<String, Integer> out = new LinkedHashMap<>();
        counters.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(limit)
                .forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    private record PriceSummary(BigDecimal min, BigDecimal avg, BigDecimal max) {
    }

    private String safe(Integer value) {
        return value == null ? "-" : value.toString();
    }
}
