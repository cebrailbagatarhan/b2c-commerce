package com.harf29.commerce.staff;

import java.util.Set;

public record StaffPrincipal(long staffId, String email, Set<String> roles) {}
