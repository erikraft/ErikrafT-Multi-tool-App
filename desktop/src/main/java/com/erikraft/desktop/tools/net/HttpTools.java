package com.erikraft.desktop.tools.net;

import com.erikraft.desktop.tools.AbstractTool;
import com.erikraft.desktop.tools.Tool;
import com.erikraft.desktop.tools.ToolContext;
import com.erikraft.desktop.tools.ToolRegistry;
import com.erikraft.desktop.ui.Ui;
import java.awt.BorderLayout;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** HTTP request inspection and a bounded load generator (a desktop port of HttpStressEngine). */
public final class HttpTools {
    private HttpTools() {}

    public static List<Tool> all() {
        return List.of(new HttpClientTool(), new HttpStressTool());
    }

    static final class HttpClientTool extends AbstractTool {
        HttpClientTool() {
            super("net.http", ToolRegistry.NETWORK, "HTTP Request",
                "Sends an HTTP request and shows status, headers and a bounded body preview.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Follows redirects and negotiates TLS with the host's trust store."), BorderLayout.NORTH);

            JTextField url = Ui.textField("https://example.com");
            JTextField method = Ui.textField("GET");
            JButton send = Ui.button("Send");
            JTextArea out = Ui.outputArea(18);

            JPanel controls = toolbar();
            controls.add(method); method.setColumns(6);
            controls.add(url); url.setColumns(38);
            controls.add(send);

            send.addActionListener(e -> {
                String u = url.getText().trim();
                if (u.isEmpty()) return;
                String m = method.getText().trim().toUpperCase();
                out.setText("");
                send.setEnabled(false);
                ctx.background(() -> send(u, m), text -> {
                    out.setText(text);
                    out.setCaretPosition(0);
                    send.setEnabled(true);
                }, err -> {
                    out.append("Request failed: " + err.getMessage() + "\n");
                    send.setEnabled(true);
                });
            });

            JPanel center = new JPanel(new BorderLayout());
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static String send(String url, String method) throws Exception {
            HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(15))
                .build();
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(25))
                .header("User-Agent", "ErikrafT-Multi-tool-Desktop/1.0");
            if (method.equals("GET") || method.equals("HEAD")) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.method(method, HttpRequest.BodyPublishers.ofString(""));
            }
            long start = System.currentTimeMillis();
            HttpResponse<byte[]> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            long elapsed = System.currentTimeMillis() - start;
            StringBuilder sb = new StringBuilder();
            sb.append("HTTP ").append(response.statusCode()).append("  (").append(elapsed).append(" ms)\n\n");
            response.headers().map().forEach((k, v) ->
                sb.append(k).append(": ").append(String.join(", ", v)).append('\n'));
            sb.append('\n');
            byte[] body = response.body();
            int preview = Math.min(body.length, 120_000);
            sb.append("Body: ").append(body.length).append(" bytes")
              .append(body.length > preview ? " (preview truncated)" : "").append("\n\n");
            sb.append(new String(body, 0, preview, java.nio.charset.StandardCharsets.UTF_8));
            return sb.toString();
        }
    }

    /** Bounded concurrent load generator. Requests are unlimited only within the time window. */
    static final class HttpStressTool extends AbstractTool {
        HttpStressTool() {
            super("net.stress", ToolRegistry.NETWORK, "HTTP Stress Lab",
                "Measures throughput with bounded concurrent GET requests for a fixed time.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 8));
            root.setOpaque(false);
            root.add(header("Target only systems you own or are authorised to test. Load is capped by threads and duration."), BorderLayout.NORTH);

            JTextField url = Ui.textField("https://example.com");
            JTextField threads = Ui.textField("16");
            JTextField seconds = Ui.textField("10");
            JButton run = Ui.button("Start");
            JButton stop = Ui.ghostButton("Stop");
            JTextArea out = Ui.outputArea(16);

            JPanel controls = toolbar();
            controls.add(url); url.setColumns(30);
            controls.add(Ui.dim("threads")); controls.add(threads); threads.setColumns(4);
            controls.add(Ui.dim("seconds")); controls.add(seconds); seconds.setColumns(4);
            controls.add(run);
            controls.add(stop);

            final AtomicLong requests = new AtomicLong();
            final AtomicLong errors = new AtomicLong();
            final AtomicLong bytes = new AtomicLong();
            final boolean[] running = {false};

            run.addActionListener(e -> {
                String u = url.getText().trim();
                if (u.isEmpty() || running[0]) return;
                int t = clamp(parse(threads.getText(), 16), 1, 128);
                int secs = clamp(parse(seconds.getText(), 10), 1, 120);
                running[0] = true;
                requests.set(0); errors.set(0); bytes.set(0);
                out.setText("Running " + t + " threads for " + secs + "s against " + u + "\n");
                run.setEnabled(false);
                ctx.background(() -> {
                    stress(u, t, secs, requests, errors, bytes, () -> running[0]);
                    return null;
                }, ignored -> {
                    double rps = requests.get() / (double) secs;
                    out.append("\nCompleted.\n");
                    out.append("Requests : " + requests.get() + "\n");
                    out.append("Errors   : " + errors.get() + "\n");
                    out.append("Bytes    : " + bytes.get() + "\n");
                    out.append("Rate     : " + String.format("%.1f req/s", rps) + "\n");
                    running[0] = false;
                    run.setEnabled(true);
                }, err -> {
                    out.append("Failed: " + err.getMessage() + "\n");
                    running[0] = false;
                    run.setEnabled(true);
                });
            });
            stop.addActionListener(e -> running[0] = false);

            JPanel center = new JPanel(new BorderLayout());
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.scroll(out), BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }

        private static void stress(String url, int threads, int seconds, AtomicLong requests,
                                   AtomicLong errors, AtomicLong bytes, java.util.function.BooleanSupplier alive) {
            HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "ErikrafT-Multi-tool-Desktop/1.0")
                .GET().build();
            long deadline = System.currentTimeMillis() + seconds * 1000L;
            List<Thread> workers = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Thread worker = new Thread(() -> {
                    while (System.currentTimeMillis() < deadline && alive.getAsBoolean()) {
                        try {
                            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                            requests.incrementAndGet();
                            bytes.addAndGet(response.body() == null ? 0 : response.body().length);
                        } catch (Exception e) {
                            errors.incrementAndGet();
                        }
                    }
                });
                worker.setDaemon(true);
                worker.start();
                workers.add(worker);
            }
            for (Thread worker : workers) {
                try { worker.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            }
        }
    }

    static int parse(String value, int fallback) {
        try { return Integer.parseInt(value.trim()); } catch (Exception e) { return fallback; }
    }

    static int clamp(int value, int lo, int hi) {
        return Math.max(lo, Math.min(hi, value));
    }
}
