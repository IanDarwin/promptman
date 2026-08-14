package com.promptmanager.ai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

/**
 * Shared HTTP plumbing for REST-based AI providers.
 *
 * <p>Subclasses supply:
 * <ul>
 *   <li>{@link #buildRequestBody(String)} — single-turn JSON payload</li>
 *   <li>{@link #buildRequestBody(List)} — multi-turn JSON payload (optional override)</li>
 *   <li>{@link #parseResponseBody(String)} — extract the reply text from JSON</li>
 *   <li>{@link #endpointUrl()} — the full POST URL</li>
 *   <li>{@link #apiKey()} — Bearer token / API key, or empty string if none</li>
 * </ul>
 */
public abstract class AbstractRestProvider implements AiProvider {

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    // ---- Template methods ----

    protected abstract String endpointUrl();
    protected abstract String apiKey();
    protected abstract String buildRequestBody(String prompt) throws AiException;
    protected abstract String parseResponseBody(String responseBody) throws AiException;

    /**
     * Build a JSON request body for a full conversation history.
     *
     * <p>The default implementation serialises the history as a standard
     * OpenAI-style {@code messages} array, which works for OpenAI, Ollama,
     * llama-cpp, and Claude (all use the same role/content shape).
     * Gemini overrides this because it uses a different schema
     * ({@code contents} / {@code parts}, and {@code "model"} instead of
     * {@code "assistant"}).
     *
     * <p>Subclasses that need provider-specific serialisation should override
     * this method; subclasses that are happy with the OpenAI shape do not.
     */
    protected String buildRequestBody(List<Conversation.Message> history) throws AiException {
        StringBuilder sb = new StringBuilder("{");
        appendModelField(sb);   // hook for subclasses that need a model name
        sb.append("\"messages\":[");
        String sys = getSystemMessage();
        if (!sys.isBlank()) {
            sb.append("{\"role\":\"system\",\"content\":\"")
              .append(jsonEscape(sys)).append("\"},");
        }
        for (int i = 0; i < history.size(); i++) {
            Conversation.Message m = history.get(i);
            sb.append("{\"role\":\"").append(jsonEscape(m.role()))
              .append("\",\"content\":\"").append(jsonEscape(m.content())).append("\"}");
            if (i < history.size() - 1) sb.append(",");
        }
        sb.append("]}");
        return sb.toString();
    }

    /**
     * Hook called by the default {@link #buildRequestBody(List)} to prepend
     * a {@code "model":"..."} field.  Returns nothing by default (providers
     * that don't need a model field, or that embed it elsewhere, can ignore
     * this).  Subclasses such as {@link OpenAiProvider} override it.
     */
    protected void appendModelField(StringBuilder sb) {
        // no-op by default
    }

    // ---- Shared HTTP execution ----

    @Override
    public String complete(String prompt) throws AiException {
        if (prompt == null || prompt.isBlank()) {
            throw new AiException("Prompt must not be blank");
        }
        return send(buildRequestBody(prompt));
    }

    @Override
    public String complete(List<Conversation.Message> history) throws AiException {
        if (history == null || history.isEmpty()) {
            throw new AiException("Conversation history must not be empty");
        }
        return send(buildRequestBody(history));
    }

    /** Shared HTTP POST used by both complete() overloads. */
    protected String send(String body) throws AiException {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(endpointUrl()))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json");

        String key = apiKey();
        if (key != null && !key.isBlank()) {
            builder.header("Authorization", "Bearer " + key);
        }
        builder.POST(HttpRequest.BodyPublishers.ofString(body));

        HttpResponse<String> response;
        try {
            response = HTTP_CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AiException("Network error contacting " + getName() + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException("Request to " + getName() + " was interrupted", e);
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new AiException(getName() + " returned HTTP " + response.statusCode()
                    + ": " + truncate(response.body(), 200));
        }

        return parseResponseBody(response.body());
    }

    @Override
    public boolean isAvailable() {
        try {
            complete("Say OK");
            return true;
        } catch (AiException e) {
            return false;
        }
    }

    // ---- JSON helpers ----

    protected static String jsonString(String json, String key) throws AiException {
        String search = "\"" + key + "\"";
        int keyIdx = json.indexOf(search);
        if (keyIdx < 0) throw new AiException("Key '" + key + "' not found in JSON response");
        int colon = json.indexOf(':', keyIdx + search.length());
        if (colon < 0) throw new AiException("Malformed JSON: no colon after key '" + key + "'");
        int start = json.indexOf('"', colon + 1);
        if (start < 0) throw new AiException("Malformed JSON: no string value for key '" + key + "'");
        int end = start + 1;
        while (end < json.length()) {
            if (json.charAt(end) == '\\') { end += 2; continue; }
            if (json.charAt(end) == '"')  { break; }
            end++;
        }
        return json.substring(start + 1, end)
                   .replace("\\n", "\n")
                   .replace("\\t", "\t")
                   .replace("\\\"", "\"")
                   .replace("\\\\", "\\");
    }

    protected static String jsonEscape(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private static String truncate(String s, int max) {
        return s == null ? "" : s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
