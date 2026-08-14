package com.promptmanager.ui;

import com.promptmanager.ai.AiException;
import com.promptmanager.ai.AiProvider;
import com.promptmanager.ai.Conversation;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.util.function.Supplier;

/**
 * A panel that shows a live conversation transcript and lets the user
 * continue the chat by submitting new messages.
 *
 * <p>The panel owns the {@link Conversation} instance.  It is given a
 * {@link Supplier} for the initial prompt text (from the main Wording field)
 * so it can seed the first turn when the user starts a new conversation,
 * without holding a reference to the full MainWindow.
 *
 * <p>Each send operation runs on a background thread (via {@link SwingWorker})
 * so the UI stays responsive during inference — important for slow local models.
 *
 * Layout:
 * <pre>
 *   ┌─ Conversation ──────────────────────┐
 *   │  [transcript area — scrollable]     │
 *   │─────────────────────────────────────│
 *   │  [input field]        [Send] [Clear]│
 *   └─────────────────────────────────────┘
 * </pre>
 */
public class ConversationPanel extends JPanel {

    private final Supplier<String>  wordingSupplier;   // reads the Wording field
    private final Supplier<AiProvider> providerSupplier; // reads the active provider

    private final Conversation conversation = new Conversation();

    // ---- UI ----
    private final JTextArea transcriptArea = new JTextArea();
    private final JTextField inputField    = new JTextField();
    private final JButton    sendBtn       = new JButton("Send");
    private final JButton    clearBtn      = new JButton("New Conversation");
    private final JLabel     statusLabel   = new JLabel(" ");

    public ConversationPanel(Supplier<String> wordingSupplier,
                             Supplier<AiProvider> providerSupplier) {
        this.wordingSupplier  = wordingSupplier;
        this.providerSupplier = providerSupplier;
        buildUI();
        wireActions();
    }

    // =========================================================
    //  UI construction
    // =========================================================

    private void buildUI() {
        setLayout(new BorderLayout(4, 4));
        setBorder(new TitledBorder("Conversation"));

        // Transcript (read-only, scrollable)
        transcriptArea.setEditable(false);
        transcriptArea.setLineWrap(true);
        transcriptArea.setWrapStyleWord(true);
        transcriptArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JScrollPane scroll = new JScrollPane(transcriptArea);
        scroll.setPreferredSize(new Dimension(0, 200));
        add(scroll, BorderLayout.CENTER);

        // Input row
        JPanel inputRow = new JPanel(new BorderLayout(4, 0));
        inputField.setToolTipText("Type a follow-up message, or leave blank to send the Prompt text");
        inputRow.add(inputField, BorderLayout.CENTER);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        btnPanel.add(sendBtn);
        btnPanel.add(clearBtn);
        inputRow.add(btnPanel, BorderLayout.EAST);

        JPanel south = new JPanel(new BorderLayout(0, 2));
        south.add(inputRow,    BorderLayout.CENTER);
        south.add(statusLabel, BorderLayout.SOUTH);
        statusLabel.setForeground(Color.GRAY);

        add(south, BorderLayout.SOUTH);
    }

    private void wireActions() {
        sendBtn.addActionListener(e -> onSend());
        clearBtn.addActionListener(e -> onClear());

        // Enter in the input field triggers Send
        inputField.addActionListener(e -> onSend());
    }

    // =========================================================
    //  Actions
    // =========================================================

    /**
     * Programmatically seeds the conversation with the given text and submits
     * it immediately — equivalent to the user typing it and clicking Send.
     * Called by MainWindow's "Send to AI" button.
     */
    public void sendPrompt(String text) {
        if (text == null || text.isBlank()) return;
        inputField.setText(text);
        onSend();
    }

    private void onSend() {
        AiProvider provider = providerSupplier.get();
        if (provider == null) {
            setStatus("No AI provider selected. Choose one in Settings.", true);
            return;
        }

        // If the input field is empty, use the Wording field as the message
        String userText = inputField.getText().trim();
        if (userText.isEmpty()) {
            userText = wordingSupplier.get().trim();
        }
        if (userText.isEmpty()) {
            setStatus("Enter a message or load a prompt first.", true);
            return;
        }

        conversation.addUser(userText);
        appendToTranscript("You", userText);
        inputField.setText("");
        setStatus("Waiting for " + provider.getName() + "…", false);
        setInputEnabled(false);

        // Run inference on a background thread
        final String userMsg = userText;
        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() throws Exception {
                return provider.complete(conversation.getHistory());
            }

            @Override
            protected void done() {
                setInputEnabled(true);
                try {
                    String reply = get();
                    conversation.addAssistant(reply);
                    appendToTranscript(provider.getName(), reply);
                    setStatus("Done — " + conversation.size() / 2 + " exchange(s) in this session.", false);
                } catch (Exception ex) {
                    // Roll back the user turn we optimistically added
                    // (simplest approach: clear and re-display without the failed exchange)
                    conversation.getHistory();  // history is immutable view; rollback below
                    rollbackLastUserTurn(userMsg);
                    String msg = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
                    setStatus("Error: " + msg, true);
                }
            }
        };
        worker.execute();
    }

    private void onClear() {
        int confirm = JOptionPane.showConfirmDialog(this,
                "Start a new conversation? The current transcript will be lost.",
                "New Conversation", JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) return;
        conversation.clear();
        transcriptArea.setText("");
        inputField.setText("");
        setStatus("Conversation cleared — ready for a new session.", false);
    }

    // =========================================================
    //  Helpers
    // =========================================================

    private void appendToTranscript(String speaker, String text) {
        String separator = transcriptArea.getText().isEmpty() ? "" : "\n\n";
        transcriptArea.append(separator + "── " + speaker + " ──\n" + text);
        // Scroll to bottom
        transcriptArea.setCaretPosition(transcriptArea.getDocument().getLength());
    }

    /**
     * If the AI call failed, remove the last user message from the history
     * and redraw the transcript so the user can try again.
     */
    private void rollbackLastUserTurn(String userMsg) {
        // Conversation is immutable from outside; rebuild it minus the last entry
        var history = conversation.getHistory();
        conversation.clear();
        for (var m : history) {
            if (m.role().equals(Conversation.Message.USER) && m.content().equals(userMsg)) {
                break;   // stop before the failed user turn
            }
            if (m.role().equals(Conversation.Message.USER)) conversation.addUser(m.content());
            else conversation.addAssistant(m.content());
        }
        // Redraw transcript from the rolled-back history
        transcriptArea.setText("");
        conversation.getHistory().forEach(m -> {
            String speaker = Conversation.Message.ASSISTANT.equals(m.role()) ? "AI" : "You";
            appendToTranscript(speaker, m.content());
        });
    }

    private void setStatus(String msg, boolean isError) {
        statusLabel.setText(msg);
        statusLabel.setForeground(isError ? Color.RED : Color.GRAY);
    }

    private void setInputEnabled(boolean enabled) {
        inputField.setEnabled(enabled);
        sendBtn.setEnabled(enabled);
        clearBtn.setEnabled(enabled);
    }

    /** Returns the live {@link Conversation} — useful for future persistence. */
    public Conversation getConversation() {
        return conversation;
    }
}
