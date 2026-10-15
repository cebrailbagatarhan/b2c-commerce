package com.harf29.commerce.staff;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Administrator-triggered bulk re-encryption of staff TOTP secrets with the current
 * {@code STAFF_TOTP_ENCRYPTION_KEY}. Sign-in already rotates lazily; this job covers accounts that do
 * not sign in before an old key has to be retired.
 *
 * <p>A dry run only reads and is always allowed. A real run needs {@code STAFF_TOTP_REKEY_ENABLED=true}
 * (default off). Each account is handled in its own transaction under the credential row lock, so a
 * concurrent sign-in or a second run cannot overwrite a newer ciphertext (the update is guarded by the
 * fingerprint that was decrypted). Rows whose key is not configured are reported and left untouched.
 * Nothing secret is returned or audited, only counts.
 */
@Service
public class StaffTotpRekeyService {
    private final StaffTwoFactorRepository repository;
    private final StaffTotpCipher cipher;
    private final StaffProperties properties;
    private final StaffAuditRepository audit;
    private final TransactionTemplate tx;

    public StaffTotpRekeyService(
        StaffTwoFactorRepository repository,
        StaffTotpCipher cipher,
        StaffProperties properties,
        StaffAuditRepository audit,
        PlatformTransactionManager transactionManager
    ) {
        this.repository = repository;
        this.cipher = cipher;
        this.properties = properties;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * @param total credential rows
     * @param alreadyCurrent rows already on the current key
     * @param rotated rows re-encrypted (or, in a dry run, that would be)
     * @param unreadable rows whose key is not configured or whose data is corrupt; left untouched
     * @param recoveryCodeAccountsToRegenerate accounts with unused recovery codes hashed under an unknown or older key
     */
    public record Report(
        boolean dryRun, int total, int alreadyCurrent, int rotated, int unreadable,
        int recoveryCodeAccountsToRegenerate, int previousKeysConfigured
    ) {}

    public Report run(boolean dryRun, Long actorId) {
        if (!cipher.available()) throw new StaffTotpCipher.TwoFactorUnavailableException();
        if (!dryRun && !properties.isTotpRekeyEnabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Yeniden şifreleme kapalı (STAFF_TOTP_REKEY_ENABLED). Önce deneme çalıştırmasını kullanın.");
        }
        String current = cipher.fingerprint();
        int total = repository.countCredentials();
        int rotated = 0;
        int unreadable = 0;
        int concurrent = 0;
        var stale = repository.staffIdsNotOnKey(current);
        for (long staffId : stale) {
            Boolean ok = tx.execute(status -> rekeyOne(staffId, current, dryRun));
            if (ok == null) concurrent++; // already rotated meanwhile (a sign-in got there first)
            else if (ok) rotated++;
            else unreadable++;
        }
        Report report = new Report(dryRun, total, total - stale.size() + concurrent, rotated, unreadable,
            repository.accountsWithRecoveryCodesNotOnKey(current), cipher.previousKeyCount());
        if (!dryRun) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("rotated", rotated);
            meta.put("unreadable", unreadable);
            meta.put("recoveryCodeAccountsToRegenerate", report.recoveryCodeAccountsToRegenerate());
            audit.record(actorId, "STAFF_2FA_REKEY", "STAFF_TOTP_KEYS", "all", meta);
        }
        return report;
    }

    /** true = rotated (or would be), false = unreadable, null = nothing to do any more. */
    private Boolean rekeyOne(long staffId, String current, boolean dryRun) {
        var credential = repository.lock(staffId).orElse(null);
        if (credential == null || cipher.isCurrent(credential.keyFingerprint())) return null;
        byte[] secret;
        try {
            secret = cipher.decrypt(staffId, credential.secretCiphertext(), credential.keyFingerprint());
        } catch (StaffTotpCipher.TwoFactorUnavailableException exception) {
            return false;
        }
        if (dryRun) return true;
        return repository.rekey(staffId, credential.keyFingerprint(), cipher.encrypt(staffId, secret), current) ? Boolean.TRUE : null;
    }
}
