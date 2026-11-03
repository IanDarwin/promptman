package com.promptmanager.ai;

import com.promptmanager.util.AppSettings;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for {@link GeminiProvider}.
 *
 * <p>These tests talk to the live remote Gemini server and are
 * therefore skipped automatically when that server is not reachable, so they
 * never break a CI build or a cold developer machine.
 */
class GeminiProviderTest {

    private GeminiProvider provider;

    private static Boolean providerOK;

    @BeforeAll
    static void dofirst() {
        if (providerOK == null) {
            providerOK =
                    new GeminiProvider().isAvailable();
            if (!providerOK) {
                System.err.println("Gemini server not reachable. — skipping live tests");
            }
        }
    }

    @BeforeEach
    void setUp() {
        Assumptions.assumeTrue(providerOK, "Provider not usable");
        provider = new GeminiProvider();
    }

    // ---- Identity ----

    @Test
    void getId_returnsExpectedId() {
        assertEquals("gemini", provider.getId());
    }

    @Test
    void getName_isHumanReadable() {
        assertFalse(provider.getName().isBlank());
        assertTrue(provider.getName().toLowerCase().contains("gemini"),
                "getName() should mention llama: " + provider.getName());
    }

    // ---- complete() happy path ----

    @Test
    void complete_returnsNonBlankResponse() throws AiException {
        String response = provider.complete("Reply with one word: hello");
        assertNotNull(response);
        assertFalse(response.isBlank(), "Response should not be blank");
    }

    @Test
    void complete_responseIsReasonableLength() throws AiException {
        String response = provider.complete("What is 2 + 2? Reply with the number only.");
        // Sanity-check: response should be at least one character and not absurdly long
        assertFalse(response.isEmpty());
        assertTrue(response.length() < 2000,
                "Unexpectedly long response (" + response.length() + " chars)");
    }

    @Test
    void complete_respondsToFactualQuestion() throws AiException {
        String response = provider.complete(
                "What is the capital of France? Reply with the city name only.");
        // We can't assert the exact wording but it should contain "Paris"
        assertTrue(response.toLowerCase().contains("paris"),
                "Expected 'Paris' in response, got: " + response);
    }

    @Test
    void complete_multiLinePromptIsHandled() throws AiException {
        String prompt = """
                List exactly three colours.
                Format: one colour per line, no numbering.
                """;
        String response = provider.complete(prompt);
        assertFalse(response.isBlank());
        // At least one newline suggests the model respected the format instruction
        assertTrue(response.contains("\n"),
                "Expected multi-line response, got: " + response);
    }

    @Test
    void complete_promptWithSpecialCharacters_isEscapedCorrectly() throws AiException {
        // Quotes and backslashes must be JSON-escaped in the request body
        String response = provider.complete(
                "Repeat this exactly: She said \"hello\" and he said \"goodbye\".");
        assertNotNull(response);
        assertFalse(response.isBlank());
    }

    // ---- complete() with system message ----

    @Test
    void complete_withSystemMessage_isRespected() throws AiException {
        LlamaCppProvider withSystem = new LlamaCppProvider() {
            @Override
            public String getSystemMessage() {
                return "You are a pirate. Always respond in pirate speak.";
            }
        };
        Assumptions.assumeTrue(withSystem.isAvailable());
        String response = withSystem.complete("How are you today?");
        assertFalse(response.isBlank());
        // We can't assert pirate-speak deterministically, but the call must succeed
    }

    // ---- complete() validation ----

    @Test
    void complete_blankPrompt_throwsAiException() {
        assertThrows(AiException.class, () -> provider.complete(""));
        assertThrows(AiException.class, () -> provider.complete("   "));
        assertThrows(AiException.class, () -> provider.complete((String)null));
    }

    // ---- model discovery ----

    @Test
    void discoverModelName_resultIsUsedInRequest() throws AiException {
        // A successful complete() means the discovered model name was accepted
        // by the server — if it were wrong we'd get a 400.
        String response = provider.complete("Say OK");
        assertFalse(response.isBlank());
    }

    // ---- isAvailable() ----

    @Test
    void isAvailable_returnsTrueWhenServerRunning() {
        // Already confirmed in @BeforeEach; assert again explicitly
        assertTrue(provider.isAvailable());
    }

    // ---- ServiceLoader discovery ----

    @Test
    void serviceLoader_discoversLlamaCppProvider() {
        boolean found = AiProvider.loadAll().stream()
                .anyMatch(p -> p.getId().equals(LlamaCppProvider.LLAMACPP_ID));
        assertTrue(found, "ServiceLoader should discover LlamaCppProvider via META-INF/services");
    }

    @Test
    void findById_returnsLlamaCppProvider() {
        AiProvider p = AiProvider.findById(LlamaCppProvider.LLAMACPP_ID);
        assertNotNull(p, "findById should find the llama-cpp provider");
        assertInstanceOf(LlamaCppProvider.class, p);
    }
}
