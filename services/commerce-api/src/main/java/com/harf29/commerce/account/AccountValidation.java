package com.harf29.commerce.account;

import java.util.Locale;
import java.util.regex.Pattern;

public final class AccountValidation {
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private AccountValidation() {}

    public static String normalizedEmail(String email) {
        if (email == null) throw new IllegalArgumentException("Email is required.");
        String value = email.trim().toLowerCase(Locale.ROOT);
        if (value.length() > 320 || !EMAIL.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid email.");
        }
        return value;
    }

    public static void password(String password) {
        if (password == null || password.length() < 10 || password.length() > 128) {
            throw new IllegalArgumentException("Password must be 10-128 characters.");
        }
    }

    public static CustomerAddressRepository.AddressInput address(
        CustomerAddressRepository.AddressInput input
    ) {
        if (input == null) throw new IllegalArgumentException("Address is required.");
        required(input.label(), 80, "label");
        required(input.recipientName(), 180, "recipientName");
        required(input.addressLine1(), 320, "addressLine1");
        required(input.district(), 160, "district");
        required(input.city(), 160, "city");
        String phone = normalizedTurkishMobile(input.phone());
        optional(input.addressLine2(), 320, "addressLine2");
        optional(input.postalCode(), 24, "postalCode");
        return new CustomerAddressRepository.AddressInput(
            input.label().trim(),
            input.recipientName().trim(),
            phone,
            input.addressLine1().trim(),
            input.addressLine2(),
            input.district().trim(),
            input.city().trim(),
            input.postalCode(),
            input.defaultShipping(),
            input.defaultBilling()
        );
    }

    /** Optional profile phone: blank clears it, otherwise a normalized +90 mobile number. */
    public static String optionalPhone(String value) {
        return value == null || value.isBlank() ? null : normalizedTurkishMobile(value);
    }

    /** Optional display name: blank clears it; control characters and over-long names are rejected. */
    public static String optionalFullName(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim().replaceAll("\\s+", " ");
        if (trimmed.length() > 180 || trimmed.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid fullName.");
        }
        return trimmed;
    }

    private static String normalizedTurkishMobile(String value) {
        if (value == null || value.isBlank() || !value.matches("[0-9+() .-]+")) {
            throw new IllegalArgumentException("Invalid phone.");
        }

        String digits = value.replaceAll("\\D", "");
        if (digits.startsWith("0090")) {
            digits = digits.substring(4);
        } else if (digits.startsWith("90") && digits.length() == 12) {
            digits = digits.substring(2);
        } else if (digits.startsWith("0") && digits.length() == 11) {
            digits = digits.substring(1);
        }

        if (!digits.matches("5\\d{9}")) {
            throw new IllegalArgumentException("Invalid phone.");
        }
        return "+90" + digits;
    }

    private static void required(String value, int max, String field) {
        if (value == null || value.isBlank() || value.trim().length() > max) {
            throw new IllegalArgumentException("Invalid " + field + ".");
        }
    }

    private static void optional(String value, int max, String field) {
        if (value != null && value.trim().length() > max) {
            throw new IllegalArgumentException("Invalid " + field + ".");
        }
    }
}
