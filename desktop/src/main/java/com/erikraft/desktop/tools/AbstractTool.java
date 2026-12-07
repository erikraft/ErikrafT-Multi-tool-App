package com.erikraft.desktop.tools;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;

/** Boilerplate shared by the concrete tools. */
public abstract class AbstractTool implements Tool {
    private final String id;
    private final String category;
    private final String title;
    private final String description;

    protected AbstractTool(String id, String category, String title, String description) {
        this.id = id;
        this.category = category;
        this.title = title;
        this.description = description;
    }

    @Override public String id() { return id; }
    @Override public String category() { return category; }
    @Override public String title() { return title; }
    @Override public String description() { return description; }

    /** Standard header (title + how-to line) that every tool panel starts with. */
    protected JPanel header(String howto) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(0, 0, 10, 0));
        JLabel title = com.erikraft.desktop.ui.Ui.title(title());
        panel.add(title, BorderLayout.NORTH);
        if (howto != null && !howto.isBlank()) {
            JLabel hint = com.erikraft.desktop.ui.Ui.subtitle(howto);
            hint.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
            panel.add(hint, BorderLayout.SOUTH);
        }
        return panel;
    }

    protected JPanel toolbar() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        panel.setOpaque(false);
        return panel;
    }
}
