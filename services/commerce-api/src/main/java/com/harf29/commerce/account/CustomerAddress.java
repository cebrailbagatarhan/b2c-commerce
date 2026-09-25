package com.harf29.commerce.account;

public record CustomerAddress(
    long id,
    String label,
    String recipientName,
    String phone,
    String addressLine1,
    String addressLine2,
    String district,
    String city,
    String postalCode,
    String countryCode,
    boolean defaultShipping,
    boolean defaultBilling
) {}
