package com.promptmanager.ai;

import com.promptmanager.util.AppSettings;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Provider for Google Gemini via the Generative Language REST API.
 *
 * <p>Auth uses the {@code X-goog-api-key} header (not a query parameter
 * or {@code Authorization: Bearer}).
 *
 * Settings keys:
 * <pre>
 *   ai.gemini.apiKey = AIza...
 *   ai.gemini.model  = gemini-2.0-flash-latest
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
        var str = BASE_URL + model() + ":generateContent";
        // System.out.println("endpointUrl = " + str);
        return str;
    }

    /** Not used - Gemini auth goes in X-goog-api-key, handled in complete(). */
    @Override
    protected String apiKey() { return ""; }

    /**
     * Overrides the base implementation to inject the {@code X-goog-api-key} header.
     */
    @Override
    public String complete(String prompt) throws AiException {
        if (prompt == null || prompt.isBlank()) {
            throw new AiException("Prompt must not be blank");
        }
        String key = geminiApiKey();
        if (key.isBlank()) {
            throw new AiException("No API key configured for Gemini. Set ai.gemini.apiKey in Settings.");
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(endpointUrl()))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type",    "application/json")
                .header("X-goog-api-key",  key)
                .POST(HttpRequest.BodyPublishers.ofString(buildRequestBody(prompt)))
                .build();
        // System.out.println("GeminiProvider::complete request = " + request);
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

        final String result = parseResponseBody(response.body());
        // System.out.println("GeminiProvider::complete result = " + result);
        return result;
    }

    @Override
    protected String buildRequestBody(String prompt) throws AiException {
        String sys = getSystemMessage();
        StringBuilder sb = new StringBuilder("{");
        if (!sys.isBlank()) {
            sb.append("\"systemInstruction\":{\"parts\":[{\"text\":\"")
              .append(jsonEscape(sys))
              .append("\"}]},");
        }
        sb.append("\"contents\":[{\"parts\":[{\"text\":\"")
          .append(jsonEscape(prompt))
          .append("\"}]}]}");
        return sb.toString();
    }

    @Override
    protected String parseResponseBody(String body) throws AiException {
        // {"candidates":[{"content":{"parts":[{"text":"..."}],...},...}],...}
        int partsIdx = body.indexOf("\"parts\"");
        if (partsIdx < 0) throw new AiException("No 'parts' field in Gemini response: " + body);
        return jsonString(body.substring(partsIdx), "text");
    }
}
