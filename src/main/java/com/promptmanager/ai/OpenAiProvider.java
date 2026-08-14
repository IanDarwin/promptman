package com.promptmanager.ai;

import com.promptmanager.util.AppSettings;

/**
 * Provider for OpenAI-compatible APIs (ChatGPT, Ollama, llama-cpp).
 *
 * Settings keys:
 * <pre>
 *   ai.openai.baseUrl = https://api.openai.com/v1
 *   ai.openai.apiKey  = sk-...
 *   ai.openai.model   = gpt-4o
 * </pre>
 */
public class OpenAiProvider extends AbstractRestProvider {

    public static final String ID = "openai";

    private static final String DEFAULT_BASE_URL = "https://api.openai.com/v1";
    private static final String DEFAULT_MODEL    = "gpt-4o";

    @Override public String getId()   { return ID; }
    @Override public String getName() { return "ChatGPT (OpenAI)"; }

    @Override
    protected String endpointUrl() {
        String base = AppSettings.getInstance().getProviderSetting(ID, "baseUrl", DEFAULT_BASE_URL);
        return base.replaceAll("/+$", "") + "/chat/completions";
    }

    @Override
    protected String apiKey() {
        return AppSettings.getInstance().getProviderSetting(ID, "apiKey", "");
    }

    protected String model() {
        return AppSettings.getInstance().getProviderSetting(ID, "model", DEFAULT_MODEL);
    }

    /**
     * Prepend {@code "model":"..."} for the default history serialiser in
     * {@link AbstractRestProvider#buildRequestBody(java.util.List)}.
     */
    @Override
    protected void appendModelField(StringBuilder sb) {
        sb.append("\"model\":\"").append(jsonEscape(model())).append("\",");
    }

    @Override
    protected String buildRequestBody(String prompt) throws AiException {
        String sys = getSystemMessage();
        StringBuilder sb = new StringBuilder("{");
        appendModelField(sb);
        sb.append("\"messages\":[");
        if (!sys.isBlank()) {
            sb.append("{\"role\":\"system\",\"content\":\"").append(jsonEscape(sys)).append("\"},");
        }
        sb.append("{\"role\":\"user\",\"content\":\"").append(jsonEscape(prompt)).append("\"}");
        sb.append("]}");
        return sb.toString();
    }

    @Override
    protected String parseResponseBody(String body) throws AiException {
        int msgIdx = body.indexOf("\"message\"");
        if (msgIdx < 0) throw new AiException("No 'message' field in OpenAI response: " + body);
        return jsonString(body.substring(msgIdx), "content");
    }
}
