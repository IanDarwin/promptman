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
 * Provider for Google Gemini via the Generative Language REST API.
 *
 * <p>Auth uses the {@code X-goog-api-key} header.
 * Gemini uses {@code "contents"}/{@code "parts"} rather than
 * {@code "messages"}, and uses {@code "model"} instead of
 * {@code "assistant"} for the AI role.
 *
 * Settings keys:
 * <pre>
 *   ai.gemini.apiKey = AIza...
 *   ai.gemini.model  = gemini-flash-latest
 * </pre>
 */
public class GeminiProvider extends AbstractRestProvider {

    public static final String ID = "gemini";

    private static final String BASE_URL      =
            "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final String DEFAULT_MODEL = "gemini-flash-latest";

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override public String getId()   { return ID; }
    @Override public String getName() { return "Gemini (Google)"; }

    private String geminiApiKey() {
        return AppSettings.getInstance().getProviderSetting(ID, "apiKey", "");
    }

    private String model() {
        return AppSettings.getInstance().getProviderSetting(ID, "model", DEFAULT_MODEL);
    }

    @Override
    protected String endpointUrl() {
        return BASE_URL + model() + ":generateContent";
    }

    /** Not used — Gemini auth goes in X-goog-api-key, handled in geminiSend(). */
    @Override
    protected String apiKey() { return ""; }

    // ---- complete() overrides: inject X-goog-api-key header ----

    @Override
    public String complete(String prompt) throws AiException {
        if (prompt == null || prompt.isBlank()) {
            throw new AiException("Prompt must not be blank");
        }
        return geminiSend(buildRequestBody(prompt));
    }

    @Override
    public String complete(List<Conversation.Message> history) throws AiException {
        if (history == null || history.isEmpty()) {
            throw new AiException("Conversation history must not be empty");
        }
        return geminiSend(buildRequestBody(history));
    }

    /** Shared HTTP POST with the Gemini-specific auth header. */
    private String geminiSend(String body) throws AiException {
        String key = geminiApiKey();
        if (key.isBlank()) {
            throw new AiException("No API key configured for Gemini. Set ai.gemini.apiKey in Settings.");
        }
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(endpointUrl()))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type",   "application/json")
                .header("X-goog-api-key", key)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response;
        try {
            response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AiException("Network error contacting Gemini: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException("Request to Gemini was interrupted", e);
        }

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new AiException("Gemini returned HTTP " + response.statusCode()
                    + ": " + response.body());
        }
        return parseResponseBody(response.body());
    }

    // ---- Request body builders ----

    @Override
    protected String buildRequestBody(String prompt) throws AiException {
        String sys = getSystemMessage();
        StringBuilder sb = new StringBuilder("{");
        if (!sys.isBlank()) {
            sb.append("\"systemInstruction\":{\"parts\":[{\"text\":\"")
              .append(jsonEscape(sys)).append("\"}]},");
        }
        sb.append("\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":\"")
          .append(jsonEscape(prompt))
          .append("\"}]}]}");
        return sb.toString();
    }

    /**
     * Serialises the full history for Gemini.
     * Gemini calls the AI role {@code "model"}, not {@code "assistant"},
     * and uses {@code contents[].parts[].text} rather than
     * {@code messages[].content}.
     */
    @Override
    protected String buildRequestBody(List<Conversation.Message> history) throws AiException {
        String sys = getSystemMessage();
        StringBuilder sb = new StringBuilder("{");
        if (!sys.isBlank()) {
            sb.append("\"systemInstruction\":{\"parts\":[{\"text\":\"")
              .append(jsonEscape(sys)).append("\"}]},");
        }
        sb.append("\"contents\":[");
        for (int i = 0; i < history.size(); i++) {
            Conversation.Message m = history.get(i);
            // Gemini uses "model" where everyone else uses "assistant"
            String geminiRole = Conversation.Message.ASSISTANT.equals(m.role()) ? "model" : "user";
            sb.append("{\"role\":\"").append(geminiRole)
              .append("\",\"parts\":[{\"text\":\"").append(jsonEscape(m.content())).append("\"}]}");
            if (i < history.size() - 1) sb.append(",");
        }
        sb.append("]}");
        return sb.toString();
    }

    @Override
    protected String parseResponseBody(String body) throws AiException {
        int partsIdx = body.indexOf("\"parts\"");
        if (partsIdx < 0) throw new AiException("No 'parts' field in Gemini response: " + body);
        return jsonString(body.substring(partsIdx), "text");
    }
}
