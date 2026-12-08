package com.erikraft.desktop.ui;

import com.erikraft.desktop.core.AppPaths;
import com.erikraft.desktop.core.ConfigStore;
import com.erikraft.desktop.core.Log;
import com.erikraft.desktop.music.MusicPlayer;
import com.erikraft.desktop.tools.Tool;
import com.erikraft.desktop.tools.ToolContext;
import com.erikraft.desktop.tools.ToolRegistry;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

/** The application shell: sidebar navigation, top bar and the active tool surface. */
public final class MainWindow {
    private final JFrame frame = new JFrame("ErikrafT Multi-tool");
    private final ToolContext context = new ToolContext(frame);
    private final Map<String, JComponent> cache = new HashMap<>();
    private final JPanel content = new JPanel(new BorderLayout());
    private final JPanel sidebar = new JPanel();
    private final JLabel barTitle = Ui.title("ErikrafT Multi-tool");
    private final JLabel barSubtitle = Ui.dim("");
    private JTextField search;
    private Tool active;

    public MainWindow() {
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.setMinimumSize(new Dimension(980, 640));
        frame.setSize(1280, 820);
        frame.setLocationRelativeTo(null);
        context.setOnThemeChanged(this::rebuildForTheme);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                MusicPlayer.instance().close();
                ConfigStore.instance().save();
                frame.dispose();
                System.exit(0);
            }
        });
        buildShell();
    }

    public void show() {
        SwingUtilities.invokeLater(() -> {
            frame.setVisible(true);
            selectFirstTool();
        });
    }

    private void buildShell() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.background());
        root.add(buildTopBar(), BorderLayout.NORTH);
        root.add(buildSidebarContainer(), BorderLayout.WEST);
        content.setBackground(Theme.background());
        content.setBorder(new EmptyBorder(18, 20, 18, 20));
        root.add(content, BorderLayout.CENTER);
        root.add(buildStatusBar(), BorderLayout.SOUTH);
        frame.setContentPane(root);
    }

    private JComponent buildTopBar() {
        JPanel bar = new RoundedPanel(0, Theme.surface(), Theme.border());
        bar.setLayout(new BorderLayout());
        bar.setBorder(new EmptyBorder(12, 18, 12, 18));
        JPanel text = new JPanel(new BorderLayout());
        text.setOpaque(false);
        barTitle.setFont(Ui.font(Font.BOLD, 17f));
        barTitle.setForeground(Theme.text());
        barSubtitle.setForeground(Theme.textDim());
        text.add(barTitle, BorderLayout.NORTH);
        text.add(barSubtitle, BorderLayout.SOUTH);
        bar.add(text, BorderLayout.WEST);

        JPanel actions = new JPanel();
        actions.setOpaque(false);
        actions.setLayout(new javax.swing.BoxLayout(actions, javax.swing.BoxLayout.X_AXIS));
        JButton theme = Ui.ghostButton(Theme.dark ? "Light" : "Dark");
        theme.addActionListener(e -> {
            Theme.dark = !Theme.dark;
            ConfigStore.instance().setBoolean("darkTheme", Theme.dark);
            ConfigStore.instance().save();
            rebuildForTheme();
        });
        JButton mute = Ui.ghostButton(MusicPlayer.instance().isMuted() ? "Unmute" : "Mute");
        mute.addActionListener(e -> {
            MusicPlayer.instance().toggleMute();
            mute.setText(MusicPlayer.instance().isMuted() ? "Unmute" : "Mute");
        });
        actions.add(theme);
        actions.add(Box.createHorizontalStrut(8));
        actions.add(mute);
        bar.add(actions, BorderLayout.EAST);
        return bar;
    }

    private JComponent buildSidebarContainer() {
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setBackground(Theme.background());
        wrapper.setPreferredSize(new Dimension(272, 100));
        wrapper.setBorder(new EmptyBorder(12, 12, 12, 6));

        search = Ui.textField("Search tools…");
        search.addCaretListener(e -> buildSidebar(search.getText()));
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.setBorder(new EmptyBorder(0, 0, 10, 0));
        top.add(search, BorderLayout.CENTER);

        sidebar.setLayout(new javax.swing.BoxLayout(sidebar, javax.swing.BoxLayout.Y_AXIS));
        sidebar.setBackground(Theme.background());
        JScrollPane scroll = Ui.scroll(sidebar);
        scroll.getVerticalScrollBar().setUnitIncrement(14);

        wrapper.add(top, BorderLayout.NORTH);
        wrapper.add(scroll, BorderLayout.CENTER);
        buildSidebar("");
        return wrapper;
    }

    private void buildSidebar(String filter) {
        sidebar.removeAll();
        String needle = filter == null ? "" : filter.trim().toLowerCase();
        Map<String, List<Tool>> map = ToolRegistry.byCategory();
        for (Map.Entry<String, List<Tool>> entry : map.entrySet()) {
            List<Tool> tools = entry.getValue();
            List<Tool> visible = tools.stream().filter(t ->
                needle.isEmpty() || t.title().toLowerCase().contains(needle) || t.description().toLowerCase().contains(needle)
                    || java.util.Arrays.stream(t.keywords()).anyMatch(k -> k.toLowerCase().contains(needle))).toList();
            if (visible.isEmpty()) continue;
            JLabel category = new JLabel(entry.getKey().toUpperCase());
            category.setFont(Ui.font(Font.BOLD, 10.5f));
            category.setForeground(Theme.accent());
            category.setBorder(new EmptyBorder(12, 6, 4, 6));
            sidebar.add(category);
            for (Tool tool : visible) {
                sidebar.add(toolButton(tool));
                sidebar.add(Box.createVerticalStrut(2));
            }
        }
        sidebar.add(Box.createVerticalGlue());
        sidebar.revalidate();
        sidebar.repaint();
    }

    private JButton toolButton(Tool tool) {
        JButton button = new JButton(tool.title());
        button.setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
        button.setFont(Ui.font(Font.PLAIN, 13.5f));
        boolean selected = active != null && active.id().equals(tool.id());
        button.setForeground(selected ? (Theme.dark ? Color.BLACK : Color.WHITE) : Theme.text());
        Color base = selected ? Theme.accent() : Theme.background();
        button.setBackground(base);
        button.setOpaque(true);
        button.setBorder(new EmptyBorder(8, 12, 8, 12));
        button.setFocusPainted(false);
        button.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        button.addActionListener(e -> select(tool));
        return button;
    }

    private JComponent buildStatusBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(Theme.surface());
        bar.setBorder(new EmptyBorder(6, 16, 6, 16));
        JLabel left = Ui.dim("Data: " + AppPaths.dataDir());
        JLabel right = Ui.dim("ErikrafT Multi-tool · desktop 3.2");
        bar.add(left, BorderLayout.WEST);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private void selectFirstTool() {
        for (String category : ToolRegistry.CATEGORY_ORDER) {
            List<Tool> tools = ToolRegistry.byCategory().get(category);
            if (tools != null && !tools.isEmpty()) {
                select(tools.get(0));
                return;
            }
        }
    }

    private void select(Tool tool) {
        active = tool;
        barTitle.setText(tool.title());
        barSubtitle.setText(tool.description());
        JComponent panel = cache.computeIfAbsent(tool.id(), id -> safeBuild(tool));
        content.removeAll();
        JPanel padded = new JPanel(new BorderLayout());
        padded.setOpaque(false);
        padded.add(panel, BorderLayout.NORTH);
        JScrollPane scroll = Ui.scroll(padded);
        content.add(scroll, BorderLayout.CENTER);
        content.revalidate();
        content.repaint();
        buildSidebar(search == null ? "" : search.getText());
    }

    private JComponent safeBuild(Tool tool) {
        try {
            return tool.build(context);
        } catch (Throwable error) {
            Log.error("Tool failed to build: " + tool.id(), error);
            JPanel panel = new JPanel(new BorderLayout());
            panel.setOpaque(false);
            JLabel label = new JLabel("<html>This tool failed to initialise:<br><b>" + error + "</b></html>");
            label.setForeground(Theme.RED);
            panel.add(label, BorderLayout.NORTH);
            return panel;
        }
    }

    private void rebuildForTheme() {
        cache.clear();
        frame.setContentPane(new JPanel());
        buildShell();
        if (active != null) {
            Tool current = active;
            active = null;
            select(current);
        }
        frame.revalidate();
        frame.repaint();
    }
}
