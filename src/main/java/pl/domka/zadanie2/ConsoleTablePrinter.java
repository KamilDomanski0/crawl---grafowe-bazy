package pl.domka.zadanie2;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ConsoleTablePrinter {
    private ConsoleTablePrinter() {
    }

    public static void print(String title, List<Map<String, Object>> rows) {
        System.out.println();
        System.out.println("=== " + title + " ===");
        if (rows == null || rows.isEmpty()) {
            System.out.println("(brak wynikow)");
            return;
        }

        List<String> headers = new ArrayList<>(rows.get(0).keySet());
        int[] widths = new int[headers.size()];
        for (int i = 0; i < headers.size(); i++) {
            widths[i] = headers.get(i).length();
        }
        for (Map<String, Object> row : rows) {
            for (int i = 0; i < headers.size(); i++) {
                String value = valueAsString(row.get(headers.get(i)));
                widths[i] = Math.max(widths[i], value.length());
            }
        }

        String separator = separator(widths);
        System.out.println(separator);
        System.out.println(row(headers, widths));
        System.out.println(separator);
        for (Map<String, Object> row : rows) {
            List<String> values = new ArrayList<>(headers.size());
            for (String header : headers) {
                values.add(valueAsString(row.get(header)));
            }
            System.out.println(row(values, widths));
        }
        System.out.println(separator);
    }

    private static String valueAsString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String row(List<String> values, int[] widths) {
        StringBuilder sb = new StringBuilder("|");
        for (int i = 0; i < values.size(); i++) {
            String v = values.get(i);
            sb.append(' ').append(pad(v, widths[i])).append(" |");
        }
        return sb.toString();
    }

    private static String pad(String value, int width) {
        if (value.length() >= width) {
            return value;
        }
        return value + " ".repeat(width - value.length());
    }

    private static String separator(int[] widths) {
        StringBuilder sb = new StringBuilder("+");
        for (int w : widths) {
            sb.append("-".repeat(w + 2)).append("+");
        }
        return sb.toString();
    }
}

