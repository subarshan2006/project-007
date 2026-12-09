package com.tutorflow.report.service;

/**
 * Neutralizes spreadsheet formula-injection payloads (`=`, `+`, `-`, `@`, tab, CR)
 * before serializing arbitrary user strings to Excel or CSV cells (OWASP CSV Injection defense).
 */
public final class SpreadsheetSanitizer {

    private SpreadsheetSanitizer() {
    }

    public static String sanitizeCellText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String trimmedStart = raw.stripLeading();
        if (trimmedStart.isEmpty()) {
            return raw;
        }
        char firstRaw = raw.charAt(0);
        char firstNonSpace = trimmedStart.charAt(0);
        if (isFormulaTrigger(firstRaw) || isFormulaTrigger(firstNonSpace)) {
            return "'" + raw;
        }
        return raw;
    }

    public static String escapeCsvField(String raw) {
        String safe = sanitizeCellText(raw);
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    private static boolean isFormulaTrigger(char c) {
        return c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r';
    }
}
