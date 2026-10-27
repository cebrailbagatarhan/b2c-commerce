package com.harf29.commerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class AccountValidationTests {
    @Test
    void normalizesSupportedTurkishMobileFormats() {
        assertThat(AccountValidation.address(input("+90 555 000 0001")).phone())
            .isEqualTo("+905550000001");
        assertThat(AccountValidation.address(input("05550000001")).phone())
            .isEqualTo("+905550000001");
        assertThat(AccountValidation.address(input("5550000001")).phone())
            .isEqualTo("+905550000001");
    }

    @Test
    void rejectsRandomShortAndNonMobileNumbers() {
        assertInvalid("1234567");
        assertInvalid("+90 123 456 7890");
        assertInvalid("+90 555 000 001");
        assertInvalid("abc +90 555 000 0001");
    }

    private void assertInvalid(String phone) {
        assertThatThrownBy(() -> AccountValidation.address(input(phone)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Invalid phone.");
    }

    private CustomerAddressRepository.AddressInput input(String phone) {
        return new CustomerAddressRepository.AddressInput(
            "Ev",
            "Test Kullanıcı",
            phone,
            "Test Mahallesi 1",
            null,
            "Konak",
            "İzmir",
            "35000",
            true,
            true
        );
    }
}
