package com.erikraft.desktop.tools;

import javax.swing.JComponent;

/** A self-contained desktop tool that renders its own panel. */
public interface Tool {
    String id();

    String category();

    String title();

    String description();

    /** Builds the tool's UI. Called once and cached by the shell. */
    JComponent build(ToolContext context);

    default String[] keywords() {
        return new String[0];
    }
}
