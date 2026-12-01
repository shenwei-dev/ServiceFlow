package com.serviceflow.shared.util;





public final class SensitiveDataMasker {

    private SensitiveDataMasker() {
    }

    public static String maskPhone(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        String trimmed = value.trim();
        if (trimmed.length() < 7) {
            return "****";
        }
        return trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 4);
    }

    public static String maskAddress(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        String trimmed = value.trim();
        if (trimmed.length() <= 6) {
            return "****";
        }
        return trimmed.substring(0, 6) + "****";
    }
}
