package com.promptmanager.ai;

import com.promptmanager.util.AppSettings;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

/**
 * Provider for Anthropic's Claude via the Messages API.
 *
 * <p>Auth uses {@code x-api-key} and {@code anthropic-version} headers.
 * The system message is a top-level field, not a role in the messages array.
 * Claude supports multi-turn conversation natively via the messages array.
 *
 * Settings keys:
 * <pre>
 *   ai.claude.apiKey  = sk-ant-...
 *   ai.claude.model   = claude-sonnet-4-6
 * </pre>
 */
public class ClaudeProvider extends AbstractRestProvider {

    public static final String ID = "claude";

    private static final String ENDPOINT          = "https://api.anthropic.com/v1/messages";
    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final String DEFAULT_MODEL     = "claude-sonnet-4-6";
    private static final int    MAX_TOKENS        = 1024;

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override public String getId()   { return ID; }
    @Override public String getName() { return "Claude (Anthropic)"; }

    @Override protected String endpointUrl() { return ENDPOINT; }

    @Override
    protected String apiKey() {
        return AppSettings.getInstance().getProviderSetting(ID, "apiKey", "");
    }

    private String model() {
        return AppSettings.getInstance().getProviderSetting(ID, "model", DEFAULT_MODEL);
    }

    // ---- complete() overrides: inject Anthropic-specific headers ----

    @Override
    public String complete(String prompt) throws AiException {
        if (prompt == null || prompt.isBlank()) {
            throw new AiException("Prompt must not be blank");
        }
        return claudeSend(buildRequestBody(prompt));
    }

    @Override
    public String complete(List<Conversation.Message> history) throws AiException {
        if (history == null || history.isEmpty()) {
            throw new AiException("Conversation history must not be empty");
        }
        return claudeSend(buildRequestBody(history));
    }

    /** Shared HTTP POST with the Anthropic-specific auth headers. */
    private String claudeSend(String body) throws AiException {
        String key = apiKey();
        if (key.isBlank()) {
            throw new AiException("No API key configured for Claude. Set ai.claude.apiKey in Settings.");
        }
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(ENDPOINT))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type",      "application/json")
                .header("x-api-key",         key)
                .header("anthropic-version", ANTHROPIC_VERSION)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response;
        try {
            response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AiException("Network error contacting Claude: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException("Request to Claude was interrupted", e);
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new AiException("Claude returned HTTP " + response.statusCode()
                    + ": " + response.body());
        }
        return parseResponseBody(response.body());
    }

    // ---- Request body builders ----

    @Override
    protected String buildRequestBody(String prompt) throws AiException {
        String sys = getSystemMessage();
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"model\":\"").append(jsonEscape(model())).append("\",");
        sb.append("\"max_tokens\":").append(MAX_TOKENS).append(",");
        if (!sys.isBlank()) {
            sb.append("\"system\":\"").append(jsonEscape(sys)).append("\",");
        }
        sb.append("\"messages\":[{\"role\":\"user\",\"content\":\"")
          .append(jsonEscape(prompt)).append("\"}]}");
        return sb.toString();
    }

    /**
     * Serialises the full history for Claude.
     * Claude's messages array accepts both "user" and "assistant" roles
     * directly — no translation needed.  The system message remains
     * a top-level field rather than a role entry.
     */
    @Override
    protected String buildRequestBody(List<Conversation.Message> history) throws AiException {
        String sys = getSystemMessage();
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"model\":\"").append(jsonEscape(model())).append("\",");
        sb.append("\"max_tokens\":").append(MAX_TOKENS).append(",");
        if (!sys.isBlank()) {
            sb.append("\"system\":\"").append(jsonEscape(sys)).append("\",");
        }
        sb.append("\"messages\":[");
        for (int i = 0; i < history.size(); i++) {
            Conversation.Message m = history.get(i);
            sb.append("{\"role\":\"").append(jsonEscape(m.role()))
              .append("\",\"content\":\"").append(jsonEscape(m.content())).append("\"}");
            if (i < history.size() - 1) sb.append(",");
        }
        sb.append("]}");
        return sb.toString();
    }

    @Override
    protected String parseResponseBody(String body) throws AiException {
        int contentIdx = body.indexOf("\"content\"");
        if (contentIdx < 0) throw new AiException("No 'content' field in Claude response: " + body);
        return jsonString(body.substring(contentIdx), "text");
    }
}
