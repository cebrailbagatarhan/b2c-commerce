-- Key rotation for staff two-factor data.
--
-- staff_totp_credentials already stores the fingerprint of the key that encrypted each secret
-- (key_fingerprint), so a rotation can tell which rows still use an older key. Recovery codes are
-- stored as keyed hashes, and a hash cannot be recomputed without the plaintext code, so the key a
-- hash was made with is recorded too. Rows created before this migration are NULL = "unknown key":
-- they keep working while the old key is still listed in STAFF_TOTP_ENCRYPTION_KEY_PREVIOUS and are
-- reported by the re-encryption job as needing regeneration before that key is retired.
alter table staff_recovery_codes add column hash_key_fingerprint varchar(16);
