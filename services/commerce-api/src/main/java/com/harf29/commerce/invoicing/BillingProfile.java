package com.harf29.commerce.invoicing;

import com.harf29.commerce.checkout.CheckoutException;
import org.springframework.http.HttpStatus;

public record BillingProfile(String type, String companyName, String taxOffice, String taxId) {
    public static BillingProfile individual() {
        return new BillingProfile("INDIVIDUAL", null, null, null);
    }

    public static BillingProfile validate(BillingProfile input) {
        if (input == null) return individual(); // Existing clients remain compatible.
        if (!"INDIVIDUAL".equals(input.type()) && !"BUSINESS".equals(input.type())) {
            throw invalid("Fatura türü bireysel veya kurumsal olmalıdır.");
        }
        String id = clean(input.taxId(), 11);
        if ("INDIVIDUAL".equals(input.type())) {
            if (id != null && !id.matches("[0-9]{11}")) throw invalid("T.C. kimlik numarası girilecekse 11 rakam olmalıdır.");
            return new BillingProfile("INDIVIDUAL", null, null, id);
        }
        String name = clean(input.companyName(), 200);
        String office = clean(input.taxOffice(), 120);
        if (name == null || office == null || id == null) {
            throw invalid("Kurumsal fatura için unvan, vergi dairesi ve vergi/T.C. kimlik numarası gereklidir.");
        }
        if (!id.matches("[0-9]{10,11}")) throw invalid("Vergi/T.C. kimlik numarası 10 veya 11 rakam olmalıdır.");
        return new BillingProfile("BUSINESS", name, office, id);
    }

    private static String clean(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String result = value.trim();
        if (result.length() > max || result.codePoints().anyMatch(Character::isISOControl)) throw invalid("Fatura bilgisi geçersiz veya çok uzun.");
        return result;
    }

    private static CheckoutException invalid(String message) {
        return new CheckoutException(HttpStatus.BAD_REQUEST, message);
    }
}
