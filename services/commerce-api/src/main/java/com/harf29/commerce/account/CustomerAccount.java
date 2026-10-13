package com.harf29.commerce.account;

import java.time.Instant;

public record CustomerAccount(
    long id,
    String email,
    String passwordHash,
    Instant emailVerifiedAt,
    String status,
    String fullName,
    String phone,
    int version
) {
    public boolean verified() {
        return emailVerifiedAt != null;
    }
}
