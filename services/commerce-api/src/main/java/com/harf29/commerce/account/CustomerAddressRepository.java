package com.harf29.commerce.account;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class CustomerAddressRepository {
    private final JdbcTemplate jdbc;

    public CustomerAddressRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<CustomerAddress> list(long accountId) {
        return jdbc.query("""
            select id, label, recipient_name, phone, address_line1, address_line2,
                   district, city, postal_code, country_code,
                   is_default_shipping, is_default_billing
            from customer_addresses
            where account_id = ?
            order by is_default_shipping desc, is_default_billing desc, id
            """,
            (rs, rowNum) -> map(rs),
            accountId
        );
    }

    public Optional<CustomerAddress> find(long accountId, long addressId) {
        return jdbc.query("""
            select id, label, recipient_name, phone, address_line1, address_line2,
                   district, city, postal_code, country_code,
                   is_default_shipping, is_default_billing
            from customer_addresses
            where account_id = ? and id = ?
            """,
            (rs, rowNum) -> map(rs),
            accountId,
            addressId
        ).stream().findFirst();
    }

    @Transactional
    public CustomerAddress create(long accountId, AddressInput input) {
        prepareDefaults(accountId, input.defaultShipping(), input.defaultBilling(), null);
        Long id = jdbc.queryForObject("""
            insert into customer_addresses(
                account_id, label, recipient_name, phone, address_line1, address_line2,
                district, city, postal_code, country_code,
                is_default_shipping, is_default_billing
            )
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, 'TR', ?, ?)
            returning id
            """,
            Long.class,
            accountId,
            input.label(),
            input.recipientName(),
            input.phone(),
            input.addressLine1(),
            emptyToNull(input.addressLine2()),
            input.district(),
            input.city(),
            emptyToNull(input.postalCode()),
            input.defaultShipping(),
            input.defaultBilling()
        );
        return find(accountId, id).orElseThrow();
    }

    @Transactional
    public Optional<CustomerAddress> update(long accountId, long addressId, AddressInput input) {
        if (find(accountId, addressId).isEmpty()) return Optional.empty();
        prepareDefaults(accountId, input.defaultShipping(), input.defaultBilling(), addressId);
        jdbc.update("""
            update customer_addresses
            set label = ?, recipient_name = ?, phone = ?, address_line1 = ?, address_line2 = ?,
                district = ?, city = ?, postal_code = ?,
                is_default_shipping = ?, is_default_billing = ?, updated_at = now()
            where account_id = ? and id = ?
            """,
            input.label(),
            input.recipientName(),
            input.phone(),
            input.addressLine1(),
            emptyToNull(input.addressLine2()),
            input.district(),
            input.city(),
            emptyToNull(input.postalCode()),
            input.defaultShipping(),
            input.defaultBilling(),
            accountId,
            addressId
        );
        return find(accountId, addressId);
    }

    public boolean delete(long accountId, long addressId) {
        return jdbc.update(
            "delete from customer_addresses where account_id = ? and id = ?",
            accountId,
            addressId
        ) == 1;
    }

    private void prepareDefaults(long accountId, boolean shipping, boolean billing, Long exceptId) {
        if (shipping) {
            if (exceptId == null) {
                jdbc.update("""
                    update customer_addresses
                    set is_default_shipping = false, updated_at = now()
                    where account_id = ? and is_default_shipping = true
                    """, accountId);
            } else {
                jdbc.update("""
                    update customer_addresses
                    set is_default_shipping = false, updated_at = now()
                    where account_id = ? and is_default_shipping = true and id <> ?
                    """, accountId, exceptId);
            }
        }
        if (billing) {
            if (exceptId == null) {
                jdbc.update("""
                    update customer_addresses
                    set is_default_billing = false, updated_at = now()
                    where account_id = ? and is_default_billing = true
                    """, accountId);
            } else {
                jdbc.update("""
                    update customer_addresses
                    set is_default_billing = false, updated_at = now()
                    where account_id = ? and is_default_billing = true and id <> ?
                    """, accountId, exceptId);
            }
        }
    }

    private CustomerAddress map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new CustomerAddress(
            rs.getLong("id"),
            rs.getString("label"),
            rs.getString("recipient_name"),
            rs.getString("phone"),
            rs.getString("address_line1"),
            rs.getString("address_line2"),
            rs.getString("district"),
            rs.getString("city"),
            rs.getString("postal_code"),
            rs.getString("country_code"),
            rs.getBoolean("is_default_shipping"),
            rs.getBoolean("is_default_billing")
        );
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record AddressInput(
        String label,
        String recipientName,
        String phone,
        String addressLine1,
        String addressLine2,
        String district,
        String city,
        String postalCode,
        boolean defaultShipping,
        boolean defaultBilling
    ) {}
}
