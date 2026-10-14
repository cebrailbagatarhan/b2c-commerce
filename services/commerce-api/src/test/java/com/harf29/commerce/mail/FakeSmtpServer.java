package com.harf29.commerce.mail;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Minimal scripted SMTP server for classification tests. One scenario per instance; serves connections until closed. */
final class FakeSmtpServer implements AutoCloseable {
    enum Scenario {
        ACCEPT,
        REJECT_RCPT_550,
        REJECT_RCPT_450,
        REJECT_AUTH_535,
        REJECT_DATA_END_554,
        TEMPFAIL_DATA_END_451,
        /** Socket is closed after the message body was received, before any reply. */
        DROP_AFTER_DATA,
        /** Body received, never answered: the client read timeout fires. */
        STALL_AFTER_DATA
    }

    private final ServerSocket server;
    private final Scenario scenario;
    private final List<String> received = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger connections = new AtomicInteger();
    private volatile boolean closed;

    FakeSmtpServer(Scenario scenario) throws IOException {
        this.scenario = scenario;
        this.server = new ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress());
        Thread thread = new Thread(this::serve, "fake-smtp");
        thread.setDaemon(true);
        thread.start();
    }

    int port() {
        return server.getLocalPort();
    }

    int connections() {
        return connections.get();
    }

    List<String> receivedBodies() {
        synchronized (received) {
            return new ArrayList<>(received);
        }
    }

    private void serve() {
        while (!closed) {
            try {
                Socket socket = server.accept();
                connections.incrementAndGet();
                Thread handler = new Thread(() -> handle(socket), "fake-smtp-conn");
                handler.setDaemon(true);
                handler.start();
            } catch (IOException exception) {
                return;
            }
        }
    }

    private void handle(Socket socket) {
        try (socket) {
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            OutputStream out = socket.getOutputStream();
            reply(out, "220 fake.local ESMTP ready");
            String line;
            while ((line = in.readLine()) != null) {
                String upper = line.toUpperCase(java.util.Locale.ROOT);
                if (upper.startsWith("EHLO")) {
                    reply(out, scenario == Scenario.REJECT_AUTH_535
                        ? "250-fake.local\r\n250 AUTH PLAIN" : "250 fake.local");
                } else if (upper.startsWith("HELO")) {
                    reply(out, "250 fake.local");
                } else if (upper.startsWith("AUTH")) {
                    reply(out, "535 5.7.8 Authentication credentials invalid");
                } else if (upper.startsWith("MAIL FROM")) {
                    reply(out, "250 ok");
                } else if (upper.startsWith("RCPT TO")) {
                    if (scenario == Scenario.REJECT_RCPT_550) reply(out, "550 5.1.1 User unknown");
                    else if (scenario == Scenario.REJECT_RCPT_450) reply(out, "450 4.2.1 Mailbox temporarily unavailable");
                    else reply(out, "250 ok");
                } else if (upper.equals("DATA")) {
                    reply(out, "354 end with <CRLF>.<CRLF>");
                    StringBuilder body = new StringBuilder();
                    while ((line = in.readLine()) != null && !line.equals(".")) body.append(line).append('\n');
                    received.add(body.toString());
                    switch (scenario) {
                        case DROP_AFTER_DATA -> { return; }
                        case STALL_AFTER_DATA -> {
                            Thread.sleep(10_000);
                            return;
                        }
                        case REJECT_DATA_END_554 -> reply(out, "554 5.6.0 Message rejected as spam");
                        case TEMPFAIL_DATA_END_451 -> reply(out, "451 4.3.0 Try again later");
                        default -> reply(out, "250 2.0.0 queued");
                    }
                } else if (upper.startsWith("QUIT")) {
                    reply(out, "221 bye");
                    return;
                } else {
                    reply(out, "250 ok");
                }
            }
        } catch (IOException | InterruptedException ignored) {
            // Client went away or test finished.
        }
    }

    private static void reply(OutputStream out, String text) throws IOException {
        out.write((text + "\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    @Override
    public void close() throws IOException {
        closed = true;
        server.close();
    }
}
