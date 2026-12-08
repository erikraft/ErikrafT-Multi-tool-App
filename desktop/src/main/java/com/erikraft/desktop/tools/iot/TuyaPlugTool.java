package com.erikraft.desktop.tools.iot;

import com.erikraft.desktop.core.AppPaths;
import com.erikraft.desktop.core.ConfigStore;
import com.erikraft.desktop.core.Log;
import com.erikraft.desktop.core.Os;
import com.erikraft.desktop.tools.AbstractTool;
import com.erikraft.desktop.tools.ToolContext;
import com.erikraft.desktop.tools.ToolRegistry;
import com.erikraft.desktop.ui.Theme;
import com.erikraft.desktop.ui.Ui;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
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
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;

/**
 * Controls a Tuya smart plug over the LAN using the local protocol (no cloud).
 * Mirrors the Android module: manual DP 1 control, a DP 9 device timer and weekly
 * schedules that fire through the same local connection.
 */
public final class TuyaPlugTool extends AbstractTool {
    public static final TuyaPlugTool INSTANCE = new TuyaPlugTool();

    private TuyaPlugTool() {
        super("iot.tuya", ToolRegistry.IOT, "Tuya Plug",
            "Local control of a Tuya smart plug (device ID, IP, local key) with DP 1 switch, "
                + "DP 9 timer and weekly schedules. No cloud connection.");
    }

    @Override
    public JComponent build(ToolContext ctx) {
        ConfigStore config = ctx.config();
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setOpaque(false);
        root.add(header("Traffic stays on your LAN to TCP 6668; the local key never leaves this machine."), BorderLayout.NORTH);

        JTextField deviceId = Ui.textField("Device ID (gwId)");
        JTextField ip = Ui.textField("192.168.1.50");
        JTextField localKey = Ui.textField("16-character local key");
        JTextField port = Ui.textField("6668");
        JComboBox<String> version = new JComboBox<>(new String[]{"3.3", "3.4"});
        deviceId.setText(config.get("tuya.deviceId", ""));
        ip.setText(config.get("tuya.ip", ""));
        localKey.setText(config.get("tuya.localKey", ""));
        port.setText(config.get("tuya.port", "6668"));
        version.setSelectedItem(config.get("tuya.version", "3.3"));

        JPanel configRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        configRow.setOpaque(false);
        configRow.add(deviceId); deviceId.setColumns(18);
        configRow.add(ip); ip.setColumns(12);
        configRow.add(localKey); localKey.setColumns(16);
        configRow.add(version);
        configRow.add(port); port.setColumns(5);
        JButton save = Ui.button("Save");
        configRow.add(save);

        JToggleButton power = new JToggleButton("OFF");
        power.setFont(Ui.font(java.awt.Font.BOLD, 15f));
        JButton on = Ui.button("Turn ON");
        JButton off = Ui.ghostButton("Turn OFF");
        JButton read = Ui.ghostButton("Read status");
        JLabel status = Ui.dim("Not connected.");
        final boolean[] suppress = {false};
        JPanel powerRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        powerRow.setOpaque(false);
        powerRow.add(power);
        powerRow.add(on);
        powerRow.add(off);
        powerRow.add(read);
        powerRow.add(status);

        JTextField timerSeconds = Ui.textField("600");
        JButton setTimer = Ui.button("Set DP 9 timer");
        JButton clearTimer = Ui.ghostButton("Cancel timer (0)");
        JPanel timerRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        timerRow.setOpaque(false);
        timerRow.add(Ui.dim("seconds"));
        timerRow.add(timerSeconds); timerSeconds.setColumns(7);
        timerRow.add(setTimer);
        timerRow.add(clearTimer);

        JTextArea log = Ui.outputArea(6);
        AtomicLong idGen = new AtomicLong(System.currentTimeMillis());

        // ---- schedules ----
        JPanel scheduleList = Ui.column();
        JSpinner hour = new JSpinner(new SpinnerNumberModel(8, 0, 23, 1));
        JSpinner minute = new JSpinner(new SpinnerNumberModel(0, 0, 59, 1));
        JCheckBox turnOn = new JCheckBox("Turn ON", true);
        turnOn.setOpaque(false);
        JCheckBox[] days = new JCheckBox[7];
        String[] names = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
        JPanel addRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        addRow.setOpaque(false);
        addRow.add(Ui.dim("At")); addRow.add(hour); addRow.add(Ui.dim(":")); addRow.add(minute);
        for (int i = 0; i < 7; i++) { days[i] = new JCheckBox(names[i], i < 5); days[i].setOpaque(false); addRow.add(days[i]); }
        addRow.add(turnOn);
        JButton add = Ui.button("Add");
        addRow.add(add);

        final Runnable[] reloadRef = new Runnable[1];
        Runnable reload = () -> {
            scheduleList.removeAll();
            for (TuyaSchedule schedule : TuyaScheduler.schedules()) {
                JPanel row = new JPanel(new BorderLayout(8, 0));
                row.setOpaque(false);
                JLabel label = new JLabel(schedule.describe());
                label.setForeground(schedule.enabled() ? Theme.text() : Theme.textDim());
                JCheckBox enabled = new JCheckBox("", schedule.enabled());
                enabled.setOpaque(false);
                enabled.addActionListener(e -> {
                    TuyaScheduler.setEnabled(schedule.id(), enabled.isSelected());
                    reloadRef[0].run();
                });
                JButton delete = Ui.ghostButton("Delete");
                delete.addActionListener(e -> {
                    TuyaScheduler.delete(schedule.id());
                    reloadRef[0].run();
                });
                JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
                right.setOpaque(false);
                right.add(enabled);
                right.add(delete);
                row.add(label, BorderLayout.CENTER);
                row.add(right, BorderLayout.EAST);
                scheduleList.add(row);
                scheduleList.add(Box.createVerticalStrut(4));
            }
            scheduleList.revalidate();
            scheduleList.repaint();
        };
        reloadRef[0] = reload;

        save.addActionListener(e -> {
            config.set("tuya.deviceId", deviceId.getText().trim());
            config.set("tuya.ip", ip.getText().trim());
            config.set("tuya.localKey", localKey.getText().trim());
            config.set("tuya.port", port.getText().trim());
            config.set("tuya.version", String.valueOf(version.getSelectedItem()));
            config.save();
            log.append("Configuration saved.\n");
            TuyaScheduler.reschedule();
        });

        on.addActionListener(e -> runPower(ctx, deviceId, ip, localKey, port, version, true, power, status, log, suppress));
        off.addActionListener(e -> runPower(ctx, deviceId, ip, localKey, port, version, false, power, status, log, suppress));
        read.addActionListener(e -> runStatus(ctx, deviceId, ip, localKey, port, version, power, status, log, suppress));
        power.addActionListener(e -> {
            if (suppress[0]) return;
            runPower(ctx, deviceId, ip, localKey, port, version, power.isSelected(), power, status, log, suppress);
        });
        setTimer.addActionListener(e -> {
            int seconds = parseInt(timerSeconds.getText(), 600);
            ctx.background(() -> withClient(deviceId, ip, localKey, port, version,
                client -> client.setTimer(seconds, 9)), result -> {
                    log.append(result.ok() ? "Timer set to " + seconds + "s (DP 9).\n" : "Timer failed: " + result.error() + "\n");
                }, err -> log.append("Timer failed: " + err.getMessage() + "\n"));
        });
        clearTimer.addActionListener(e -> ctx.background(() -> withClient(deviceId, ip, localKey, port, version,
            client -> client.setTimer(0, 9)), result -> {
                log.append(result.ok() ? "Timer cleared.\n" : "Timer failed: " + result.error() + "\n");
            }, err -> log.append("Timer failed: " + err.getMessage() + "\n")));

        add.addActionListener(e -> {
            List<Integer> selected = new ArrayList<>();
            for (int i = 0; i < 7; i++) if (days[i].isSelected()) selected.add(i + 1);
            if (selected.isEmpty()) { log.append("Select at least one weekday.\n"); return; }
            TuyaScheduler.add(
                idGen.incrementAndGet(), (Integer) hour.getValue(), (Integer) minute.getValue(),
                selected, turnOn.isSelected(), deviceId, ip, localKey, port, version);
            reload.run();
        });
        reload.run();
        TuyaScheduler.reschedule();

        JPanel body = Ui.column();
        body.add(card("Device", configRow));
        body.add(Box.createVerticalStrut(10));
        body.add(card("Power (DP 1)", powerRow));
        body.add(Box.createVerticalStrut(10));
        body.add(card("Device timer (DP 9)", timerRow));
        body.add(Box.createVerticalStrut(10));
        JPanel scheduleCard = Ui.card();
        scheduleCard.setLayout(new BorderLayout(0, 8));
        scheduleCard.add(Ui.heading("Weekly schedules"), BorderLayout.NORTH);
        JPanel scheduleBody = new JPanel(new BorderLayout(0, 8));
        scheduleBody.setOpaque(false);
        scheduleBody.add(addRow, BorderLayout.NORTH);
        scheduleBody.add(scheduleList, BorderLayout.CENTER);
        scheduleCard.add(scheduleBody, BorderLayout.CENTER);
        body.add(scheduleCard);
        body.add(Box.createVerticalStrut(10));
        body.add(card("Log", Ui.scroll(log), false));

        JScrollPane scroll = Ui.scroll(body);
        root.add(scroll, BorderLayout.CENTER);
        return root;
    }

    private JPanel card(String title, JComponent content) {
        return card(title, content, true);
    }

    private JPanel card(String title, JComponent content, boolean wrap) {
        JPanel card = Ui.card();
        card.setLayout(new BorderLayout(0, 8));
        card.add(Ui.heading(title), BorderLayout.NORTH);
        card.add(content, BorderLayout.CENTER);
        return card;
    }

    private void runPower(ToolContext ctx, JTextField deviceId, JTextField ip, JTextField localKey,
                          JTextField port, JComboBox<String> version, boolean on, JToggleButton power,
                          JLabel status, JTextArea log, boolean[] suppress) {
        ctx.background(() -> withClient(deviceId, ip, localKey, port, version,
            client -> on ? client.turnOn(1) : client.turnOff(1)), result -> {
                if (result.ok()) {
                    suppress[0] = true;
                    power.setSelected(on);
                    power.setText(on ? "ON" : "OFF");
                    power.setForeground(on ? Theme.NEON_GREEN : Theme.textDim());
                    suppress[0] = false;
                    status.setText(on ? "On" : "Off");
                    log.append(on ? "Turned ON.\n" : "Turned OFF.\n");
                } else {
                    log.append("Failed: " + result.error() + "\n");
                }
            }, err -> log.append("Failed: " + err.getMessage() + "\n"));
    }

    private void runStatus(ToolContext ctx, JTextField deviceId, JTextField ip, JTextField localKey,
                           JTextField port, JComboBox<String> version, JToggleButton power,
                           JLabel status, JTextArea log, boolean[] suppress) {
        ctx.background(() -> withClient(deviceId, ip, localKey, port, version, TuyaClient::status), result -> {
            if (result.ok()) {
                boolean on = result.power();
                suppress[0] = true;
                power.setSelected(on);
                power.setText(on ? "ON" : "OFF");
                power.setForeground(on ? Theme.NEON_GREEN : Theme.textDim());
                suppress[0] = false;
                status.setText("DPS: " + result.dps());
                log.append("Status: " + result.dps() + "\n");
            } else {
                log.append("Read failed: " + result.error() + "\n");
            }
        }, err -> log.append("Read failed: " + err.getMessage() + "\n"));
    }

    private interface ClientCall {
        TuyaClient.Result apply(TuyaClient client) throws IOException;
    }

    private static TuyaClient.Result withClient(JTextField deviceId, JTextField ip, JTextField localKey,
                                                JTextField port, JComboBox<String> version, ClientCall call) throws IOException {
        try (TuyaClient client = new TuyaClient(
            deviceId.getText().trim(),
            ip.getText().trim(),
            localKey.getText().trim(),
            parseInt(port.getText(), 6668),
            String.valueOf(version.getSelectedItem()),
            6000)) {
            return call.apply(client);
        }
    }

    private static int parseInt(String value, int fallback) {
        try { return Integer.parseInt(value.trim()); } catch (Exception e) { return fallback; }
    }

    record TuyaSchedule(long id, int hour, int minute, List<Integer> days, boolean turnOn, boolean enabled) {
        String describe() {
            StringBuilder sb = new StringBuilder(String.format("%02d:%02d  ", hour, minute));
            sb.append(turnOn ? "ON  " : "OFF  ");
            String[] names = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
            for (int day : days) if (day >= 1 && day <= 7) sb.append(names[day - 1]).append(' ');
            return sb.toString();
        }
    }

    /** Client-side scheduler that fires the local protocol at the configured time. */
    static final class TuyaScheduler {
        private static final ScheduledExecutorService EXECUTOR = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "tuya-scheduler");
            t.setDaemon(true);
            return t;
        });
        private static final List<TuyaSchedule> SCHEDULES = new CopyOnWriteArrayList<>();
        private static volatile long lastCheck = System.currentTimeMillis();
        private static volatile ScheduleBinding binding = null;

        static {
            load();
            EXECUTOR.scheduleAtFixedRate(TuyaScheduler::tick, 20, 20, TimeUnit.SECONDS);
        }

        private TuyaScheduler() {}

        record ScheduleBinding(String deviceId, String ip, String localKey, int port, String version) {}

        static List<TuyaSchedule> schedules() {
            return List.copyOf(SCHEDULES);
        }

        static void add(long id, int hour, int minute, List<Integer> days, boolean turnOn,
                        JTextField deviceId, JTextField ip, JTextField localKey, JTextField port, JComboBox<String> version) {
            SCHEDULES.add(new TuyaSchedule(id, hour, minute, List.copyOf(days), turnOn, true));
            binding = new ScheduleBinding(deviceId.getText().trim(), ip.getText().trim(), localKey.getText().trim(),
                parseInt(port.getText(), 6668), String.valueOf(version.getSelectedItem()));
            persist();
        }

        static void delete(long id) {
            SCHEDULES.removeIf(s -> s.id() == id);
            persist();
        }

        static void setEnabled(long id, boolean enabled) {
            for (int i = 0; i < SCHEDULES.size(); i++) {
                TuyaSchedule s = SCHEDULES.get(i);
                if (s.id() == id) SCHEDULES.set(i, new TuyaSchedule(s.id(), s.hour(), s.minute(), s.days(), s.turnOn(), enabled));
            }
            persist();
        }

        static void reschedule() {
            lastCheck = System.currentTimeMillis();
        }

        private static void tick() {
            long now = System.currentTimeMillis();
            ZonedDateTime nowZ = ZonedDateTime.now();
            for (TuyaSchedule schedule : SCHEDULES) {
                if (!schedule.enabled() || !schedule.days().contains(nowZ.getDayOfWeek().getValue())) continue;
                long triggerMs = nowZ.toLocalDate().atTime(schedule.hour(), schedule.minute())
                    .atZone(nowZ.getZone()).toInstant().toEpochMilli();
                if (triggerMs > lastCheck && triggerMs <= now) {
                    fire(schedule);
                }
            }
            lastCheck = now;
        }

        private static void fire(TuyaSchedule schedule) {
            ScheduleBinding current = binding;
            if (current == null) return;
            try (TuyaClient client = new TuyaClient(current.deviceId(), current.ip(), current.localKey(),
                current.port(), current.version(), 6000)) {
                TuyaClient.Result result = schedule.turnOn() ? client.turnOn(1) : client.turnOff(1);
                if (result.ok()) {
                    Os.notify("Tuya Plug", schedule.turnOn() ? "Turned on by schedule" : "Turned off by schedule");
                } else {
                    Log.warn("Tuya schedule failed: " + result.error());
                }
            } catch (IOException error) {
                Log.warn("Tuya schedule error: " + error.getMessage());
            }
        }

        private static Path file() {
            return AppPaths.dataDir().resolve("tuya_schedules.txt");
        }

        private static void persist() {
            StringBuilder sb = new StringBuilder();
            ScheduleBinding current = binding;
            if (current != null) {
                sb.append("binding=").append(current.deviceId()).append('|').append(current.ip()).append('|')
                  .append(current.localKey()).append('|').append(current.port()).append('|').append(current.version()).append('\n');
            }
            for (TuyaSchedule s : SCHEDULES) {
                sb.append("schedule=").append(s.id()).append('|').append(s.hour()).append('|').append(s.minute()).append('|')
                  .append(String.join(",", s.days().stream().map(String::valueOf).toList()))
                  .append('|').append(s.turnOn()).append('|').append(s.enabled()).append('\n');
            }
            try {
                Files.createDirectories(AppPaths.dataDir());
                Files.writeString(file(), sb.toString(), StandardCharsets.UTF_8);
            } catch (IOException error) {
                Log.warn("Could not persist Tuya schedules: " + error.getMessage());
            }
        }

        private static void load() {
            try {
                if (!Files.isRegularFile(file())) return;
                for (String line : Files.readAllLines(file(), StandardCharsets.UTF_8)) {
                    if (line.startsWith("binding=")) {
                        String[] parts = line.substring(8).split("\\|", -1);
                        if (parts.length >= 5) {
                            binding = new ScheduleBinding(parts[0], parts[1], parts[2], parseInt(parts[3], 6668), parts[4]);
                        }
                    } else if (line.startsWith("schedule=")) {
                        String[] parts = line.substring(9).split("\\|", -1);
                        if (parts.length < 5) continue;
                        List<Integer> days = new ArrayList<>();
                        for (String d : parts[3].split(",")) if (!d.isBlank()) days.add(Integer.parseInt(d));
                        SCHEDULES.add(new TuyaSchedule(Long.parseLong(parts[0]), Integer.parseInt(parts[1]),
                            Integer.parseInt(parts[2]), days, Boolean.parseBoolean(parts[4]),
                            parts.length < 6 || Boolean.parseBoolean(parts[5])));
                    }
                }
            } catch (Exception error) {
                Log.warn("Could not load Tuya schedules: " + error.getMessage());
            }
        }
    }
}
