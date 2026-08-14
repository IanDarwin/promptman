package com.promptmanager.ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Holds the message history for one free-standing conversation session.
 *
 * A Conversation is a simple ordered list of (role, content) pairs.
 * It is owned by the UI layer and lives only for the duration of the
 * application session; persistence to the database is a future refinement.
 *
 * Roles follow the OpenAI/Claude convention: "user" and "assistant".
 * GeminiProvider translates "assistant" to "model" internally when
 * building its request body.
 */
public class Conversation {

    /** A single turn in the conversation. */
    public record Message(String role, String content) {
        public static final String USER      = "user";
        public static final String ASSISTANT = "assistant";
    }

    private final List<Message> history = new ArrayList<>();

    /** Append a user turn. */
    public void addUser(String content) {
        history.add(new Message(Message.USER, content));
    }

    /** Append an assistant turn. */
    public void addAssistant(String content) {
        history.add(new Message(Message.ASSISTANT, content));
    }

    /** Returns an unmodifiable view of the full history. */
    public List<Message> getHistory() {
        return Collections.unmodifiableList(history);
    }

    /** True if no messages have been exchanged yet. */
    public boolean isEmpty() {
        return history.isEmpty();
    }

    /** Number of turns (user + assistant messages combined). */
    public int size() {
        return history.size();
    }

    /** Discard all messages, resetting to a fresh session. */
    public void clear() {
        history.clear();
    }
}
