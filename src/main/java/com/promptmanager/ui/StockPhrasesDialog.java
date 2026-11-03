package com.promptmanager.ui;

import com.promptmanager.dao.StockPhraseDAO;
import com.promptmanager.model.StockPhrase;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.sql.SQLException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Dialog for browsing, applying, and managing stock phrases.
 *
 * <p>The Prepend / Replace / Append radio buttons and Apply button live here.
 * When the user clicks Apply (or double-clicks a phrase), the chosen phrase
 * is delivered to the caller via the {@code phraseConsumer} callback, keeping
 * this dialog decoupled from {@link MainWindow}.
 *
 * <p>Example construction from MainWindow:
 * <pre>
 *   new StockPhrasesDialog(this, stockPhraseDAO, this::insertPhrase).setVisible(true);
 * </pre>
 */
public class StockPhrasesDialog extends JDialog {

    private final StockPhraseDAO    dao;
    private final Consumer<String>  phraseConsumer;   // called with final text on Apply
    private final Supplier<String>  wordingSupplier;  // reads current prompt field content

    private final DefaultListModel<StockPhrase> listModel  = new DefaultListModel<>();
    private final JList<StockPhrase>            phraseList = new JList<>(listModel);
    private final JTextArea textArea = new JTextArea(3, 25);  // narrower than before

    private final JRadioButton prependRadio = new JRadioButton("Prepend");
    private final JRadioButton replaceRadio = new JRadioButton("Replace");
    private final JRadioButton appendRadio  = new JRadioButton("Append", true);

    /**
     * @param owner          parent frame
     * @param dao            data access for stock phrases
     * @param phraseConsumer called with the selected phrase text when Apply is clicked;
     *                       the caller decides what to do with it (insert into prompt field etc.)
     */
    public StockPhrasesDialog(Frame owner, StockPhraseDAO dao,
                              Consumer<String> phraseConsumer, Supplier<String> wordingSupplier) {
        super(owner, "Stock Phrases", false);   // non-modal so user can see the prompt field
        this.dao             = dao;
        this.phraseConsumer  = phraseConsumer;
        this.wordingSupplier = wordingSupplier;
        initUI();
        loadPhrases();
        pack();
        setLocationRelativeTo(owner);
    }

    /** Backwards-compatible constructor for callers that don't need Apply (e.g. tests). */
    public StockPhrasesDialog(Frame owner, StockPhraseDAO dao) {
        this(owner, dao, phrase -> { }, () -> "");
    }

    // =========================================================
    //  UI construction
    // =========================================================

    private void initUI() {
        setLayout(new BorderLayout(8, 8));
        ((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        add(buildApplyPanel(), BorderLayout.NORTH);
        add(buildEditSplit(),  BorderLayout.CENTER);
        add(buildBottomBar(),  BorderLayout.SOUTH);
    }

    /** Prepend/Replace/Append radios + Apply button — the new top section. */
    private JPanel buildApplyPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        panel.setBorder(new TitledBorder("Apply to Prompt"));

        ButtonGroup group = new ButtonGroup();
        group.add(prependRadio);
        group.add(replaceRadio);
        group.add(appendRadio);
        panel.add(prependRadio);
        panel.add(replaceRadio);
        panel.add(appendRadio);

        panel.add(Box.createHorizontalStrut(12));

        JButton applyBtn = new JButton("Apply ▶");
        applyBtn.setToolTipText("Insert the selected phrase into the Prompt field");
        applyBtn.addActionListener(e -> applyPhrase());
        panel.add(applyBtn);

        return panel;
    }

    /** Left: phrase list + reorder buttons.  Right: text editor + CRUD buttons. */
    private JSplitPane buildEditSplit() {
        // ---- Left: list ----
        JPanel listPanel = new JPanel(new BorderLayout(4, 4));
        listPanel.setBorder(new TitledBorder("Phrases"));
        phraseList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        phraseList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) onSelect();
        });
        phraseList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) applyPhrase();
            }
        });
        listPanel.add(new JScrollPane(phraseList), BorderLayout.CENTER);

        JPanel reorderPanel = new JPanel(new GridLayout(2, 1, 2, 2));
        JButton upBtn   = new JButton("▲");
        JButton downBtn = new JButton("▼");
        upBtn.setToolTipText("Move up");
        downBtn.setToolTipText("Move down");
        upBtn.addActionListener(e -> moveSelected(-1));
        downBtn.addActionListener(e -> moveSelected(1));
        reorderPanel.add(upBtn);
        reorderPanel.add(downBtn);
        listPanel.add(reorderPanel, BorderLayout.EAST);

        // ---- Right: editor ----
        JPanel editPanel = new JPanel(new BorderLayout(4, 4));
        editPanel.setBorder(new TitledBorder("Edit phrase text"));
        textArea.setLineWrap(true);
        textArea.setWrapStyleWord(true);
        editPanel.add(new JScrollPane(textArea), BorderLayout.CENTER);

        JPanel editButtons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton addBtn    = new JButton("Add New");
        JButton updateBtn = new JButton("Update");
        JButton deleteBtn = new JButton("Delete");
        addBtn.addActionListener(e -> addPhrase());
        updateBtn.addActionListener(e -> updatePhrase());
        deleteBtn.addActionListener(e -> deletePhrase());
        editButtons.add(addBtn);
        editButtons.add(updateBtn);
        editButtons.add(deleteBtn);
        editPanel.add(editButtons, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listPanel, editPanel);
        split.setDividerLocation(240);
        return split;
    }

    private JPanel buildBottomBar() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton closeBtn = new JButton("Close");
        closeBtn.addActionListener(e -> dispose());
        panel.add(closeBtn);
        return panel;
    }

    // =========================================================
    //  Actions
    // =========================================================

    private void applyPhrase() {
        StockPhrase sp = phraseList.getSelectedValue();
        if (sp == null) {
            JOptionPane.showMessageDialog(this, "Select a phrase to apply.", "Nothing selected",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String phrase  = sp.getText();
        String current = wordingSupplier.get();
        String result;
        if (replaceRadio.isSelected()) {
            result = phrase;
        } else if (prependRadio.isSelected()) {
            result = phrase + (current.isEmpty() ? "" : "\n\n" + current);
        } else { // append
            result = current + (current.isEmpty() ? "" : "\n\n") + phrase;
        }
        phraseConsumer.accept(result);
    }

    private void onSelect() {
        StockPhrase sp = phraseList.getSelectedValue();
        textArea.setText(sp == null ? "" : sp.getText());
    }

    private void addPhrase() {
        String text = textArea.getText().trim();
        if (text.isEmpty()) { showError("Please enter phrase text."); return; }
        try {
            dao.insert(new StockPhrase(text, listModel.size() + 1));
            loadPhrases();
        } catch (SQLException e) {
            showError("Could not add phrase: " + e.getMessage());
        }
    }

    private void updatePhrase() {
        StockPhrase sp = phraseList.getSelectedValue();
        if (sp == null) { showError("Select a phrase to update."); return; }
        sp.setText(textArea.getText().trim());
        try {
            dao.update(sp);
            loadPhrases();
        } catch (SQLException e) {
            showError("Could not update phrase: " + e.getMessage());
        }
    }

    private void deletePhrase() {
        StockPhrase sp = phraseList.getSelectedValue();
        if (sp == null) { showError("Select a phrase to delete."); return; }
        int confirm = JOptionPane.showConfirmDialog(this,
                "Delete this phrase?", "Confirm", JOptionPane.YES_NO_OPTION);
        if (confirm == JOptionPane.YES_OPTION) {
            try {
                dao.delete(sp.getId());
                loadPhrases();
                textArea.setText("");
            } catch (SQLException e) {
                showError("Could not delete phrase: " + e.getMessage());
            }
        }
    }

    private void moveSelected(int delta) {
        int idx    = phraseList.getSelectedIndex();
        int newIdx = idx + delta;
        if (idx < 0 || newIdx < 0 || newIdx >= listModel.size()) return;
        StockPhrase a = listModel.get(idx);
        StockPhrase b = listModel.get(newIdx);
        listModel.set(idx, b);
        listModel.set(newIdx, a);
        phraseList.setSelectedIndex(newIdx);
        try {
            dao.reorder(java.util.Collections.list(listModel.elements()));
        } catch (SQLException e) {
            showError("Could not reorder: " + e.getMessage());
        }
    }

    // =========================================================
    //  Helpers
    // =========================================================

    private void loadPhrases() {
        try {
            listModel.clear();
            for (StockPhrase sp : dao.findAll()) listModel.addElement(sp);
        } catch (SQLException e) {
            showError("Could not load stock phrases: " + e.getMessage());
        }
    }

    private void showError(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Error", JOptionPane.ERROR_MESSAGE);
    }
}
