package com.harf29.commerce.mail;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Geliştirme posta kutusu": the last rendered messages of the dev mailbox. The bean only exists
 * with {@code mail.provider=dev-mailbox} (refused in production), and the route is ADMIN-only.
 */
@RestController
@RequestMapping("/api/v1/admin/dev-mailbox")
@ConditionalOnProperty(name = "mail.provider", havingValue = DevMailboxMailSender.ID)
public class DevMailboxController {
    private final DevMailbox mailbox;

    public DevMailboxController(DevMailbox mailbox) {
        this.mailbox = mailbox;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<DevMailbox.Message> messages(@RequestParam(defaultValue = "50") int limit) {
        return mailbox.recent(Math.min(Math.max(limit, 1), 200));
    }
}
