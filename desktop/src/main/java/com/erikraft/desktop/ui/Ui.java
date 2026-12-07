package com.erikraft.desktop.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import javax.swing.border.EmptyBorder;

/** Small factory helpers that give Swing a consistent, rounded Material-like look. */
public final class Ui {
    private Ui() {}

    public static Font font(int style, float size) {
        return new Font("SansSerif", style, Math.round(size));
    }

    public static JLabel title(String text) {
        JLabel label = new JLabel(text);
        label.setFont(font(Font.BOLD, 20f));
        label.setForeground(Theme.text());
        return label;
    }

    public static JLabel subtitle(String text) {
        JLabel label = new JLabel(text);
        label.setFont(font(Font.PLAIN, 13f));
        label.setForeground(Theme.textDim());
        return label;
    }

    public static JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setFont(font(Font.BOLD, 14f));
        label.setForeground(Theme.text());
        return label;
    }

    public static JLabel dim(String text) {
        JLabel label = new JLabel(text);
        label.setFont(font(Font.PLAIN, 12f));
        label.setForeground(Theme.textDim());
        return label;
    }

    public static JPanel column() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new javax.swing.BoxLayout(panel, javax.swing.BoxLayout.Y_AXIS));
        return panel;
    }

    public static JPanel row() {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new javax.swing.BoxLayout(panel, javax.swing.BoxLayout.X_AXIS));
        return panel;
    }

    /** A rounded, bordered surface panel — the desktop analogue of MaterialCard. */
    public static JPanel card() {
        JPanel panel = new RoundedPanel(16, Theme.surface(), Theme.border());
        panel.setLayout(new BorderLayout());
        panel.setBorder(new EmptyBorder(14, 16, 14, 16));
        return panel;
    }

    public static JTextField textField(String placeholder) {
        JTextField field = new JTextField();
        field.setFont(font(Font.PLAIN, 13f));
        field.setForeground(Theme.text());
        field.setCaretColor(Theme.text());
        field.setBackground(Theme.surfaceHigh());
        field.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Theme.border(), 1, true),
            new EmptyBorder(7, 9, 7, 9)));
        field.putClientProperty("placeholder", placeholder);
        return field;
    }

    public static JTextArea outputArea(int rows) {
        JTextArea area = new JTextArea(rows, 40);
        area.setEditable(false);
        area.setFont(new Font("Monospaced", Font.PLAIN, 12));
        area.setForeground(Theme.text());
        area.setBackground(new Color(0xFF0B0F14));
        area.setCaretColor(Theme.text());
        area.setBorder(new EmptyBorder(10, 12, 10, 12));
        return area;
    }

    public static JScrollPane scroll(Component view) {
        JScrollPane pane = new JScrollPane(view);
        pane.setBorder(BorderFactory.createEmptyBorder());
        pane.getViewport().setBackground(Theme.background());
        pane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        pane.getVerticalScrollBar().setUnitIncrement(16);
        return pane;
    }

    public static JButton button(String text) {
        return button(text, Theme.accent(), Theme.dark ? Color.BLACK : Color.WHITE);
    }

    public static JButton button(String text, Color background, Color foreground) {
        JButton button = new JButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color fill = getModel().isRollover() && isEnabled() ? background.brighter() : background;
                if (!isEnabled()) fill = Theme.surfaceHigh();
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        button.setFont(font(Font.BOLD, 13f));
        button.setForeground(foreground);
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setFocusPainted(false);
        button.setBorder(new EmptyBorder(8, 16, 8, 16));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    public static JButton ghostButton(String text) {
        JButton button = button(text, Theme.surfaceHigh(), Theme.text());
        return button;
    }

    public static void spacer(JPanel box, int height) {
        box.add(javax.swing.Box.createVerticalStrut(height));
    }

    public static JPanel banner(Color accent, String message) {
        JPanel panel = new RoundedPanel(12, blend(accent, Theme.surface(), 0.14f), accent);
        panel.setLayout(new BorderLayout());
        panel.setBorder(new EmptyBorder(10, 12, 10, 12));
        JLabel label = new JLabel("<html>" + message + "</html>");
        label.setForeground(Theme.text());
        label.setFont(font(Font.PLAIN, 12.5f));
        panel.add(label, BorderLayout.CENTER);
        return panel;
    }

    public static Color blend(Color a, Color b, float ratioA) {
        float r = Math.min(1f, Math.max(0f, ratioA));
        return new Color(
            Math.round(a.getRed() * r + b.getRed() * (1 - r)),
            Math.round(a.getGreen() * r + b.getGreen() * (1 - r)),
            Math.round(a.getBlue() * r + b.getBlue() * (1 - r)));
    }

    public static void onHover(JComponent component, Runnable onClick) {
        component.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { onClick.run(); }
        });
        component.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    /** Fixed-size spacer used inside row layouts. */
    public static Component hstrut(int width) {
        return javax.swing.Box.createHorizontalStrut(width);
    }

    public static Dimension pref(int w, int h) {
        return new Dimension(w, h);
    }
}
