package pl.domka.zadanie2;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

public record AppConfig(
        DataVariant variant,
        String seedUrl,
        String openLibraryQuery,
        int openLibraryPageSize,
        String openLibraryEmail,
        int maxPages,
        int maxRecords,
        int timeoutMs,
        int retries,
        int rateLimitMs,
        int detailThreads,
        boolean enrichFromOpenLibrary,
        String neo4jUri,
        String neo4jUser,
        String neo4jPassword,
        Path outputPdf,
        double priceThreshold,
        int editionThreshold,
        int yearThreshold,
        String relationalCategory,
        String hotelCity,
        String hotelCountry,
        String relationalAmenity,
        String relationalCountry
) {
    public static AppConfig fromArgs(String[] args) {
        Map<String, String> params = parseArgs(args);

        DataVariant variant = DataVariant.parse(params.get("variant"));
        String defaultSeed = variant == DataVariant.A
                ? "https://www.airbnb.com/s/New-York--NY--United-States/homes"
                : "https://openlibrary.org/search.json";
        String seedUrl = params.getOrDefault("seedUrl", defaultSeed);
        String openLibraryQuery = params.getOrDefault("openLibraryQuery", "classic literature");
        int openLibraryPageSize = parseInt(params.get("openLibraryPageSize"), 30);
        String openLibraryEmail = params.getOrDefault(
                "openLibraryEmail",
                envOrDefault("OPENLIBRARY_EMAIL", "student.project@example.com")
        );
        int maxPages = parseInt(params.get("maxPages"), 3);
        int maxRecords = parseInt(params.get("maxRecords"), 50);
        int timeoutMs = parseInt(params.get("timeoutMs"), 12_000);
        int retries = parseInt(params.get("retries"), 3);
        int rateLimitMs = parseInt(params.get("rateLimitMs"), 400);
        int detailThreads = parseInt(params.get("detailThreads"), 6);
        boolean enrichFromOpenLibrary = parseBoolean(params.get("enrichFromOpenLibrary"), true);
        String neo4jUri = params.getOrDefault("neo4jUri", envOrDefault("NEO4J_URI", "bolt://localhost:7687"));
        String neo4jUser = params.getOrDefault("neo4jUser", envOrDefault("NEO4J_USER", "neo4j"));
        String neo4jPassword = params.getOrDefault("neo4jPassword", envOrDefault("NEO4J_PASSWORD", "neo4j"));
        Path outputPdf = Paths.get(params.getOrDefault("outputPdf", "output/raport-zadanie2.pdf"));
        double priceThreshold = parseDouble(params.get("priceThreshold"), 25.0d);
        int editionThreshold = parseInt(params.get("editionThreshold"), 25);
        int yearThreshold = parseInt(params.get("yearThreshold"), 2015);
        String relationalCategory = params.getOrDefault("relationalCategory", "Default");
        String hotelCity = params.getOrDefault("hotelCity", "New York");
        String hotelCountry = params.getOrDefault("hotelCountry", "United States");
        String relationalAmenity = params.getOrDefault("relationalAmenity", "Wifi");
        String relationalCountry = params.getOrDefault("relationalCountry", hotelCountry);

        return new AppConfig(
                variant,
                seedUrl,
                openLibraryQuery,
                openLibraryPageSize,
                openLibraryEmail,
                maxPages,
                maxRecords,
                timeoutMs,
                retries,
                rateLimitMs,
                detailThreads,
                enrichFromOpenLibrary,
                neo4jUri,
                neo4jUser,
                neo4jPassword,
                outputPdf,
                priceThreshold,
                editionThreshold,
                yearThreshold,
                relationalCategory,
                hotelCity,
                hotelCountry,
                relationalAmenity,
                relationalCountry
        );
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> params = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                continue;
            }

            String payload = arg.substring(2);
            if (payload.contains("=")) {
                String[] kv = payload.split("=", 2);
                params.put(kv[0], kv[1]);
            } else if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                params.put(payload, args[++i]);
            } else {
                params.put(payload, "true");
            }
        }
        return params;
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static int parseInt(String value, int fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static double parseDouble(String value, double fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static boolean parseBoolean(String value, boolean fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return Boolean.parseBoolean(value.trim());
    }
}
