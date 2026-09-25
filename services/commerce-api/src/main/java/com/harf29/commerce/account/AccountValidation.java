package com.harf29.commerce.account;

import java.util.Locale;
import java.util.regex.Pattern;

public final class AccountValidation {
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PHONE = Pattern.compile("^[0-9+() .-]{7,40}$");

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
        if (input.phone() == null || !PHONE.matcher(input.phone().trim()).matches()) {
            throw new IllegalArgumentException("Invalid phone.");
        }
        optional(input.addressLine2(), 320, "addressLine2");
        optional(input.postalCode(), 24, "postalCode");
        return new CustomerAddressRepository.AddressInput(
            input.label().trim(),
            input.recipientName().trim(),
            input.phone().trim(),
            input.addressLine1().trim(),
            input.addressLine2(),
            input.district().trim(),
            input.city().trim(),
            input.postalCode(),
            input.defaultShipping(),
            input.defaultBilling()
        );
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
