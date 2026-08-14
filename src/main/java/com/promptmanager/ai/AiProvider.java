package com.promptmanager.ai;

import java.util.List;
import java.util.ServiceLoader;
import java.util.ArrayList;

/**
 * Core plugin interface for AI provider implementations.
 *
 * <p>Every provider — whether a cloud REST API (Claude, ChatGPT, Gemini)
 * or a local server (Ollama, llama-cpp) — implements this interface.
 * The application discovers providers at runtime via {@link ServiceLoader};
 * third-party providers can be added by dropping a JAR on the classpath
 * that contains an implementation and a META-INF/services registration.
 *
 * <h2>Registering a provider</h2>
 * Add a file {@code META-INF/services/com.promptmanager.ai.AiProvider}
 * containing the fully-qualified class name of your implementation.
 */
public interface AiProvider {

    /**
     * Send {@code prompt} to the provider and return the response text.
     * This is a convenience method for single-turn interactions; it is
     * equivalent to calling {@link #complete(List)} with a one-element history.
     *
     * @param prompt  the user prompt; never null or blank
     * @return        the provider's response; never null
     * @throws AiException if the request fails for any reason
     */
    String complete(String prompt) throws AiException;

    /**
     * Send a full conversation history to the provider and return the
     * assistant's next response.  The last message in {@code history}
     * must have role {@link Conversation.Message#USER}.
     *
     * <p>The default implementation extracts the last user message and
     * delegates to {@link #complete(String)}, giving single-turn behaviour.
     * Providers that support multi-turn conversations override this method
     * to serialise the full history into their request body.
     *
     * @param history the full message history; must not be null or empty
     * @return        the provider's response text; never null
     * @throws AiException if the request fails
     */
    default String complete(List<Conversation.Message> history) throws AiException {
        if (history == null || history.isEmpty()) {
            throw new AiException("Conversation history must not be empty");
        }
        // Default: send only the last user message (no memory).
        // Override in providers that support the full message array.
        Conversation.Message last = history.get(history.size() - 1);
        return complete(last.content());
    }

    /**
     * Optional system message prepended to every request.
     * Defaults to an empty string (no system message).
     * Providers that don't support system messages should ignore it.
     */
    default String getSystemMessage() { return ""; }

    /**
     * Human-readable display name shown in the Settings UI,
     * e.g. {@code "Claude (Anthropic)"} or {@code "Ollama (local)"}.
     */
    String getName();

    /**
     * Short stable identifier used as the key in settings.properties,
     * e.g. {@code "claude"}, {@code "openai"}, {@code "ollama"}.
     * Must be lowercase, no spaces.
     */
    String getId();

    /**
     * Performs a lightweight check to confirm the provider is reachable
     * and (where possible) that credentials are valid.
     *
     * @return {@code true} if the provider appears ready to use
     */
    boolean isAvailable();

    /**
     * Returns all provider implementations discoverable on the current
     * classpath via {@link ServiceLoader}.
     */
    static List<AiProvider> loadAll() {
        List<AiProvider> providers = new ArrayList<>();
        ServiceLoader.load(AiProvider.class).forEach(providers::add);
        return providers;
    }

    /**
     * Finds a provider by its {@link #getId() id}, or returns {@code null}
     * if none is registered with that id.
     */
    static AiProvider findById(String id) {
        if (id == null) return null;
        return loadAll().stream()
                .filter(p -> p.getId().equalsIgnoreCase(id))
                .findFirst()
                .orElse(null);
    }

    /**
     * Finds a provider by its {@link #getName() name}, or returns {@code null}
     * if none is registered with that name.
     */
    static AiProvider findByName(String name) {
        if (name == null) return null;
        return loadAll().stream()
                .filter(p -> p.getName().equalsIgnoreCase(name))
                .findFirst()
                .orElse(null);
    }
}
