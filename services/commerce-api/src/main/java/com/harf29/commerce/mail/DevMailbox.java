package com.harf29.commerce.mail;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * In-memory "mailbox" of the last rendered messages for local development. Only exists with
 * {@code mail.provider=dev-mailbox}, which is refused outside preview mode and in production
 * profiles. Recipients are stored masked; the body is kept because the point is to follow links.
 */
public class DevMailbox {
    private final int capacity;
    private final Deque<Message> messages = new ArrayDeque<>();
    private long sequence;

    public DevMailbox(int capacity) {
        this.capacity = Math.max(1, Math.min(capacity, 1000));
    }

    public synchronized void record(String recipient, String subject, String body) {
        messages.addFirst(new Message(++sequence, OffsetDateTime.now(ZoneOffset.UTC), MailAddresses.mask(recipient), subject, body));
        while (messages.size() > capacity) messages.removeLast();
    }

    /** Newest first. */
    public synchronized List<Message> recent(int limit) {
        List<Message> out = new ArrayList<>();
        for (Message message : messages) {
            if (out.size() >= Math.max(1, limit)) break;
            out.add(message);
        }
        return out;
    }

    public synchronized void clear() {
        messages.clear();
    }

    public record Message(long id, OffsetDateTime receivedAt, String recipientMasked, String subject, String body) {}
}
