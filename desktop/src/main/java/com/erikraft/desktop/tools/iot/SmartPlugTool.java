package com.erikraft.desktop.tools.iot;

import com.erikraft.desktop.core.AppPaths;
import com.erikraft.desktop.core.Log;
import com.erikraft.desktop.core.Os;
import com.erikraft.desktop.tools.AbstractTool;
import com.erikraft.desktop.tools.ToolContext;
import com.erikraft.desktop.tools.ToolRegistry;
import com.erikraft.desktop.ui.Theme;
import com.erikraft.desktop.ui.Ui;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;

/**
 * Desktop port of the Android Smart Plug: a simulated outlet with weekly schedules,
 * real desktop notifications and JSON persistence. No hardware is required.
 */
public final class SmartPlugTool extends AbstractTool {
    public static final SmartPlugTool INSTANCE = new SmartPlugTool();

    private final SmartPlugService service = SmartPlugService.instance();

    private SmartPlugTool() {
        super("iot.smartplug", ToolRegistry.IOT, "Smart Plug",
            "Simulated outlet with manual toggle and weekly schedules that fire desktop notifications.");
    }

    @Override
    public JComponent build(ToolContext ctx) {
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setOpaque(false);
        root.add(header("State, schedules and delivery are persisted locally and survive restarts."), BorderLayout.NORTH);

        JLabel stateLabel = new JLabel();
        JLabel sourceLabel = Ui.dim("");
        JButton toggle = Ui.button("Toggle");

        javax.swing.JPanel toggleCard = new javax.swing.JPanel(new BorderLayout());
        toggleCard.setOpaque(false);
        JPanel toggleRow = Ui.row();
        toggleRow.add(stateLabel);
        toggleRow.add(Box.createHorizontalStrut(12));
        toggleRow.add(toggle);
        toggleCard.add(toggleRow, BorderLayout.WEST);
        toggleCard.add(sourceLabel, BorderLayout.SOUTH);

        javax.swing.JPanel scheduleCard = new javax.swing.JPanel(new BorderLayout(0, 8));
        scheduleCard.setOpaque(false);
        JPanel addRow = Ui.row();
        JSpinner hour = new JSpinner(new SpinnerNumberModel(8, 0, 23, 1));
        JSpinner minute = new JSpinner(new SpinnerNumberModel(0, 0, 59, 1));
        JCheckBox turnOn = new JCheckBox("Turn ON", true);
        turnOn.setOpaque(false);
        JCheckBox[] days = new JCheckBox[7];
        String[] names = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
        for (int i = 0; i < 7; i++) {
            days[i] = new JCheckBox(names[i], i < 5);
            days[i].setOpaque(false);
        }
        addRow.add(Ui.dim("At")); addRow.add(hour); addRow.add(Ui.dim(":")); addRow.add(minute);
        addRow.add(Box.createHorizontalStrut(8));
        for (JCheckBox day : days) addRow.add(day);
        addRow.add(Box.createHorizontalStrut(8));
        addRow.add(turnOn);
        JButton add = Ui.button("Add");
        addRow.add(Box.createHorizontalStrut(8));
        addRow.add(add);

        JPanel list = Ui.column();
        scheduleCard.add(addRow, BorderLayout.NORTH);
        scheduleCard.add(list, BorderLayout.CENTER);

        final Runnable[] refreshRef = new Runnable[1];
        Runnable refresh = () -> {
            boolean isOn = service.isOn();
            stateLabel.setText(isOn ? "LIGADA" : "DESLIGADA");
            stateLabel.setForeground(isOn ? Theme.NEON_GREEN : Theme.textDim());
            sourceLabel.setText("Last change: " + service.lastSource());
            list.removeAll();
            for (Schedule schedule : service.schedules()) {
                list.add(scheduleRow(schedule, service, refreshRef[0]));
                list.add(javax.swing.Box.createVerticalStrut(6));
            }
            list.revalidate();
            list.repaint();
        };
        refreshRef[0] = refresh;
        toggle.addActionListener(e -> {
            service.toggle();
            refresh.run();
        });
        add.addActionListener(e -> {
            List<Integer> selected = new ArrayList<>();
            for (int i = 0; i < 7; i++) if (days[i].isSelected()) selected.add(i + 1);
            if (selected.isEmpty()) {
                ctx.notifyUser("Smart Plug", "Select at least one weekday.");
                return;
            }
            service.addSchedule((Integer) hour.getValue(), (Integer) minute.getValue(), selected, turnOn.isSelected());
            refresh.run();
        });

        JPanel body = Ui.column();
        JPanel stateCard = Ui.card();
        stateCard.setLayout(new BorderLayout());
        stateCard.add(toggleCard, BorderLayout.NORTH);
        body.add(stateCard);
        Ui.spacer(body, 10);
        JPanel schedulesCard = Ui.card();
        schedulesCard.setLayout(new BorderLayout(0, 8));
        schedulesCard.add(Ui.heading("Weekly schedules"), BorderLayout.NORTH);
        schedulesCard.add(scheduleCard, BorderLayout.CENTER);
        body.add(schedulesCard);

        refresh.run();
        JPanel center = new JPanel(new BorderLayout());
        center.setOpaque(false);
        center.add(body, BorderLayout.NORTH);
        root.add(center, BorderLayout.CENTER);
        return root;
    }

    private javax.swing.JPanel scheduleRow(Schedule schedule, SmartPlugService service, Runnable onDelete) {
        javax.swing.JPanel row = new javax.swing.JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        JLabel label = new JLabel(schedule.describe());
        label.setForeground(schedule.enabled ? Theme.text() : Theme.textDim());
        JCheckBox enabled = new JCheckBox("", schedule.enabled);
        enabled.setOpaque(false);
        enabled.addActionListener(e -> {
            service.setEnabled(schedule.id, enabled.isSelected());
            label.setForeground(enabled.isSelected() ? Theme.text() : Theme.textDim());
        });
        JButton delete = Ui.ghostButton("Delete");
        delete.addActionListener(e -> {
            service.delete(schedule.id);
            onDelete.run();
        });
        JPanel right = Ui.row();
        right.add(enabled);
        right.add(delete);
        row.add(label, BorderLayout.CENTER);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    // ---- model + service ----

    public record Schedule(long id, int hour, int minute, List<Integer> days, boolean turnOn, boolean enabled) {
        String describe() {
            StringBuilder sb = new StringBuilder(String.format("%02d:%02d  ", hour, minute));
            sb.append(turnOn ? "ON  " : "OFF  ");
            String[] names = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
            for (int day : days) if (day >= 1 && day <= 7) sb.append(names[day - 1]).append(' ');
            return sb.toString();
        }
    }

    /** Stateful scheduler. Ticks every 20 s and fires due schedules with a desktop notification. */
    public static final class SmartPlugService {
        private static final SmartPlugService INSTANCE = new SmartPlugService();
        private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "smart-plug-scheduler");
            t.setDaemon(true);
            return t;
        });
        private final List<Schedule> schedules = new CopyOnWriteArrayList<>();
        private volatile boolean on;
        private volatile String lastSource = "—";
        private long lastCheck = System.currentTimeMillis();

        private SmartPlugService() {
            load();
            scheduler.scheduleAtFixedRate(this::tick, 20, 20, TimeUnit.SECONDS);
        }

        public static SmartPlugService instance() {
            return INSTANCE;
        }

        public boolean isOn() { return on; }
        public String lastSource() { return lastSource; }
        public List<Schedule> schedules() { return List.copyOf(schedules); }

        public synchronized void toggle() {
            setPower(!on, "manual");
        }

        public synchronized void setPower(boolean value, String source) {
            on = value;
            lastSource = source + " · " + LocalTime.now().withNano(0);
            save();
            Os.notify("Smart Plug " + (value ? "ON" : "OFF"),
                source.equals("schedule") ? "Applied by schedule" : "Applied manually");
        }

        public synchronized void addSchedule(int hour, int minute, List<Integer> days, boolean turnOn) {
            schedules.add(new Schedule(System.nanoTime(), hour, minute, List.copyOf(days), turnOn, true));
            save();
        }

        public synchronized void setEnabled(long id, boolean enabled) {
            for (int i = 0; i < schedules.size(); i++) {
                Schedule s = schedules.get(i);
                if (s.id == id) schedules.set(i, new Schedule(s.id, s.hour, s.minute, s.days, s.turnOn, enabled));
            }
            save();
        }

        public synchronized void delete(long id) {
            schedules.removeIf(s -> s.id == id);
            save();
        }

        private void tick() {
            long now = System.currentTimeMillis();
            ZonedDateTime nowZ = ZonedDateTime.now();
            for (Schedule schedule : schedules) {
                if (!schedule.enabled) continue;
                if (!schedule.days.contains(nowZ.getDayOfWeek().getValue())) continue;
                ZonedDateTime trigger = nowZ.toLocalDate().atTime(schedule.hour, schedule.minute).atZone(nowZ.getZone());
                long triggerMs = trigger.toInstant().toEpochMilli();
                if (triggerMs > lastCheck && triggerMs <= now) {
                    setPower(schedule.turnOn, "schedule");
                }
            }
            lastCheck = now;
        }

        private Path file() {
            return AppPaths.dataDir().resolve("smartplug.txt");
        }

        private void load() {
            try {
                if (!Files.isRegularFile(file())) return;
                for (String line : Files.readAllLines(file(), StandardCharsets.UTF_8)) {
                    if (line.startsWith("state=")) {
                        String[] parts = line.substring(6).split("\\|", -1);
                        on = Boolean.parseBoolean(parts[0]);
                        if (parts.length > 1) lastSource = parts[1];
                    } else if (line.startsWith("schedule=")) {
                        String[] parts = line.substring(9).split("\\|", -1);
                        if (parts.length < 5) continue;
                        long id = Long.parseLong(parts[0]);
                        int hour = Integer.parseInt(parts[1]);
                        int minute = Integer.parseInt(parts[2]);
                        List<Integer> days = new ArrayList<>();
                        for (String d : parts[3].split(",")) if (!d.isBlank()) days.add(Integer.parseInt(d));
                        boolean turnOn = Boolean.parseBoolean(parts[4]);
                        boolean enabled = parts.length < 6 || Boolean.parseBoolean(parts[5]);
                        schedules.add(new Schedule(id, hour, minute, days, turnOn, enabled));
                    }
                }
            } catch (Exception e) {
                Log.warn("Could not load smart plug state: " + e.getMessage());
            }
        }

        private void save() {
            StringBuilder sb = new StringBuilder();
            sb.append("state=").append(on).append('|').append(lastSource).append('\n');
            for (Schedule s : schedules) {
                sb.append("schedule=").append(s.id).append('|').append(s.hour).append('|').append(s.minute)
                  .append('|').append(String.join(",", s.days.stream().map(String::valueOf).toList()))
                  .append('|').append(s.turnOn).append('|').append(s.enabled).append('\n');
            }
            try {
                Files.createDirectories(AppPaths.dataDir());
                Files.writeString(file(), sb.toString(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                Log.warn("Could not save smart plug state: " + e.getMessage());
            }
        }
    }
}
