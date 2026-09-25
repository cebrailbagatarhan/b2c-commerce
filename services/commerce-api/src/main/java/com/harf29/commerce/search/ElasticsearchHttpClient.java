package com.harf29.commerce.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

public class ElasticsearchHttpClient {
    private final SearchProperties properties;
    private final HttpClient http;
    private final ObjectMapper json;

    public ElasticsearchHttpClient(
        SearchProperties properties,
        HttpClient http,
        ObjectMapper json
    ) {
        this.properties = properties;
        this.http = http;
        this.json = json;
    }

    public boolean enabled() {
        return properties.isEnabled();
    }

    public String alias() {
        return properties.getAlias();
    }

    public JsonNode get(String path) {
        return request("GET", path, null, false);
    }

    public JsonNode getAllowNotFound(String path) {
        return request("GET", path, null, true);
    }

    public JsonNode put(String path, Object body) {
        return request("PUT", path, body, false);
    }

    public JsonNode post(String path, Object body) {
        return request("POST", path, body, false);
    }

    public JsonNode delete(String path) {
        return request("DELETE", path, null, true);
    }

    public JsonNode bulk(String ndjson) {
        ensureEnabled();
        HttpRequest.Builder builder = requestBuilder("/_bulk?refresh=wait_for")
            .header("Content-Type", "application/x-ndjson")
            .POST(HttpRequest.BodyPublishers.ofString(ndjson, StandardCharsets.UTF_8));
        authorize(builder);
        return send(builder.build(), false);
    }

    public String encodePath(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private JsonNode request(String method, String path, Object body, boolean allowNotFound) {
        ensureEnabled();
        HttpRequest.Builder builder = requestBuilder(path);
        authorize(builder);

        String payload = null;
        if (body != null) {
            try {
                payload = json.writeValueAsString(body);
            } catch (IOException exception) {
                throw new IllegalArgumentException("Cannot serialize Elasticsearch request.", exception);
            }
            builder.header("Content-Type", "application/json");
        }

        switch (method) {
            case "GET" -> builder.GET();
            case "DELETE" -> builder.DELETE();
            case "PUT" -> builder.PUT(HttpRequest.BodyPublishers.ofString(payload == null ? "" : payload));
            case "POST" -> builder.POST(HttpRequest.BodyPublishers.ofString(payload == null ? "" : payload));
            default -> throw new IllegalArgumentException("Unsupported HTTP method: " + method);
        }

        return send(builder.build(), allowNotFound);
    }

    private HttpRequest.Builder requestBuilder(String path) {
        String base = properties.getBaseUrl();
        if (base == null || base.isBlank()) {
            throw new SearchEngineUnavailableException("Elasticsearch base URL is not configured.");
        }
        String normalizedBase = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        String normalizedPath = path.startsWith("/") ? path : "/" + path;

        return HttpRequest.newBuilder(URI.create(normalizedBase + normalizedPath))
            .timeout(Duration.ofMillis(Math.max(500, properties.getRequestTimeoutMillis())))
            .header("Accept", "application/json");
    }

    private void authorize(HttpRequest.Builder builder) {
        if (properties.getApiKey() != null && !properties.getApiKey().isBlank()) {
            builder.header("Authorization", "ApiKey " + properties.getApiKey());
            return;
        }

        if (properties.getUsername() != null && !properties.getUsername().isBlank()) {
            String raw = properties.getUsername() + ":" + (properties.getPassword() == null ? "" : properties.getPassword());
            String token = Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
            builder.header("Authorization", "Basic " + token);
        }
    }

    private JsonNode send(HttpRequest request, boolean allowNotFound) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (allowNotFound && response.statusCode() == 404) {
                return json.createObjectNode().put("found", false);
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new SearchEngineUnavailableException(
                    "Elasticsearch returned HTTP " + response.statusCode() + " for " + request.uri()
                );
            }
            if (response.body() == null || response.body().isBlank()) {
                return json.createObjectNode();
            }
            return json.readTree(response.body());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new SearchEngineUnavailableException("Elasticsearch request interrupted.", exception);
        } catch (IOException | IllegalArgumentException exception) {
            throw new SearchEngineUnavailableException("Elasticsearch request failed.", exception);
        }
    }

    private void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new SearchEngineUnavailableException("Elasticsearch is disabled.");
        }
    }
}
