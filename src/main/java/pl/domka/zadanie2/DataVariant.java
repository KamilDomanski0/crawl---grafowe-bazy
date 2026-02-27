package pl.domka.zadanie2;

public enum DataVariant {
    A,
    B;

    public static DataVariant parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return B;
        }
        try {
            return DataVariant.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return B;
        }
    }
}

