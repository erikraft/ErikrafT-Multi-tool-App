package com.erikraft.desktop.tools.dl;

import com.erikraft.desktop.core.Os;
import com.erikraft.desktop.tools.AbstractTool;
import com.erikraft.desktop.tools.Tool;
import com.erikraft.desktop.tools.ToolContext;
import com.erikraft.desktop.tools.ToolRegistry;
import com.erikraft.desktop.ui.Theme;
import com.erikraft.desktop.ui.Ui;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.io.File;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** Desktop port of the Android chunked HTTP Range downloader with a progress grid. */
public final class DownloadTools {
    private static final long MAX_CHUNK = 8L * 1024 * 1024;
    private static final long MIN_CHUNK = 1L * 1024 * 1024;
    private static final int MAX_CHUNKS = 4096;
    private static final int STREAMS = 4;
    private static final int RETRIES = 4;

    private DownloadTools() {}

    public static List<Tool> all() {
        return List.of(new ChunkedDownloadTool(), new TorrentTool());
    }

    static final class ChunkedDownloadTool extends AbstractTool {
        ChunkedDownloadTool() {
            super("dl.chunked", ToolRegistry.DOWNLOADS, "Chunked Downloader",
                "Parallel HTTP Range download; each square in the grid is one chunk up to 8 MiB.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 10));
            root.setOpaque(false);
            root.add(header("Splits the file into Range requests streamed by four workers, with retry and a 20 s read watchdog."), BorderLayout.NORTH);

            JTextField url = Ui.textField("https://example.com/file.iso");
            JTextField dir = Ui.textField(com.erikraft.desktop.core.AppPaths.defaultDownloadDir().toString());
            JButton choose = Ui.ghostButton("Folder…");
            JButton start = Ui.button("Download");
            JButton cancel = Ui.ghostButton("Cancel");
            ProgressGrid grid = new ProgressGrid();
            grid.setPreferredSize(new Dimension(600, 150));
            JTextArea log = Ui.outputArea(8);

            JPanel controls = toolbar();
            controls.add(url); url.setColumns(34);
            controls.add(dir); dir.setColumns(20);
            controls.add(choose);
            controls.add(start);
            controls.add(cancel);

            final DownloadJob[] job = {null};
            choose.addActionListener(e -> {
                JFileChooser chooser = new JFileChooser(dir.getText());
                chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                if (chooser.showOpenDialog(ctx.owner()) == JFileChooser.APPROVE_OPTION) {
                    dir.setText(chooser.getSelectedFile().getAbsolutePath());
                }
            });
            cancel.addActionListener(e -> { if (job[0] != null) job[0].cancelled.set(true); });

            start.addActionListener(e -> {
                String u = url.getText().trim();
                if (u.isEmpty()) return;
                File target = new File(dir.getText().trim(), fileName(u));
                log.setText("Starting " + u + "\nTarget: " + target.getAbsolutePath() + "\n");
                grid.setChunks(List.of());
                DownloadJob d = new DownloadJob();
                job[0] = d;
                start.setEnabled(false);
                ctx.background(() -> {
                    d.run(u, target, () -> ToolContext.onEdt(grid::repaint));
                    return null;
                }, ignored -> {
                    log.append("\n" + d.message + "\n");
                    if (d.saved != null) log.append("Saved: " + d.saved.getAbsolutePath() + "\n");
                    if (d.saved != null) ctx.notifyUser("Download finished", d.saved.getName());
                    start.setEnabled(true);
                }, err -> {
                    log.append("Failed: " + err.getMessage() + "\n");
                    start.setEnabled(true);
                });
            });

            grid.setModel(() -> job[0] == null ? List.of() : job[0].chunks);
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            JPanel body = new JPanel(new BorderLayout(0, 8));
            body.setOpaque(false);
            body.add(grid, BorderLayout.NORTH);
            body.add(Ui.scroll(log), BorderLayout.CENTER);
            center.add(body, BorderLayout.CENTER);
            root.add(center, BorderLayout.CENTER);
            return root;
        }
    }

    /** Explicit, honest replacement for the Android BitTorrent module. */
    static final class TorrentTool extends AbstractTool {
        TorrentTool() {
            super("dl.torrent", ToolRegistry.DOWNLOADS, "BitTorrent (system hand-off)",
                "Hands a .torrent or magnet link to the desktop's BitTorrent client.");
        }

        @Override
        public JComponent build(ToolContext ctx) {
            JPanel root = new JPanel(new BorderLayout(0, 10));
            root.setOpaque(false);
            root.add(header("The Android build embeds libtorrent4j. On Linux the download is delegated to a system client."), BorderLayout.NORTH);
            JTextField link = Ui.textField("magnet:?xt=urn:btih:… or /path/to/file.torrent");
            JButton open = Ui.button("Open with system client");
            JButton file = Ui.ghostButton("Choose .torrent…");
            JTextArea out = Ui.outputArea(6);
            JPanel controls = toolbar();
            controls.add(link); link.setColumns(40);
            controls.add(file);
            controls.add(open);
            file.addActionListener(e -> {
                JFileChooser chooser = new JFileChooser();
                if (chooser.showOpenDialog(ctx.owner()) == JFileChooser.APPROVE_OPTION) {
                    link.setText(chooser.getSelectedFile().getAbsolutePath());
                }
            });
            open.addActionListener(e -> {
                String value = link.getText().trim();
                if (value.isEmpty()) return;
                if (value.startsWith("magnet:")) {
                    Os.openUri(value);
                    out.append("Handed magnet link to the system handler.\n");
                } else {
                    Os.openUri("file://" + value);
                    out.append("Handed " + value + " to the system handler.\n");
                }
            });
            JPanel center = new JPanel(new BorderLayout(0, 8));
            center.setOpaque(false);
            center.add(controls, BorderLayout.NORTH);
            center.add(Ui.banner(Theme.AMBER,
                "BitTorrent is not bundled in the .deb because it needs a native libtorrent build. " +
                "Install a client such as <b>Transmission</b> or <b>qBittorrent</b> and use this hand-off, " +
                "or run the Android build for the embedded engine."), BorderLayout.CENTER);
            center.add(Ui.scroll(out), BorderLayout.SOUTH);
            root.add(center, BorderLayout.CENTER);
            return root;
        }
    }

    static final class Chunk {
        final int index;
        final long start;
        volatile long end;
        volatile long written;
        volatile String status = "pending";
        Chunk(int index, long start, long end) {
            this.index = index; this.start = start; this.end = end;
        }
    }

    static final class DownloadJob {
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final List<Chunk> chunks = new CopyOnWriteArrayList<>();
        volatile long total = -1;
        volatile String message = "";
        volatile File saved;

        void run(String url, File target, Runnable onProgress) throws Exception {
            Probe probe = probe(url);
            if (!probe.rangeSupported || probe.total <= 0) {
                downloadSingle(url, target, probe.total, onProgress);
                return;
            }
            total = probe.total;
            long chunkSize = chooseChunkSize(total);
            buildChunks(total, chunkSize);
            message = "Downloading " + chunks.size() + " chunks with " + STREAMS + " streams.";
            ExecutorService pool = Executors.newFixedThreadPool(Math.min(STREAMS, Math.max(1, chunks.size())));
            ConcurrentLinkedQueue<Chunk> queue = new ConcurrentLinkedQueue<>(chunks);
            for (int i = 0; i < Math.min(STREAMS, Math.max(1, chunks.size())); i++) {
                pool.submit(() -> {
                    while (!cancelled.get()) {
                        Chunk chunk = queue.poll();
                        if (chunk == null) break;
                        downloadChunk(url, target, chunk, onProgress);
                    }
                });
            }
            pool.shutdown();
            pool.awaitTermination(1, TimeUnit.HOURS);
            if (cancelled.get()) {
                message = "Cancelled.";
                return;
            }
            boolean allDone = chunks.stream().allMatch(c -> c.status.equals("done"));
            if (allDone) {
                saved = target;
                message = "Completed: " + target.getName();
            } else {
                message = "One or more chunks failed after " + RETRIES + " attempts.";
            }
            onProgress.run();
        }

        private void downloadChunk(String url, File target, Chunk chunk, Runnable onProgress) {
            int attempt = 0;
            while (attempt < RETRIES && !cancelled.get()) {
                chunk.status = attempt == 0 ? "active" : "retry";
                onProgress.run();
                try (RandomAccessFile raf = new RandomAccessFile(target, "rw")) {
                    raf.seek(chunk.start);
                    HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(15_000);
                    conn.setReadTimeout(20_000);
                    conn.setRequestProperty("Range", "bytes=" + chunk.start + "-" + (chunk.end - 1));
                    conn.setRequestProperty("User-Agent", "ErikrafT-Multi-tool-Desktop/1.0");
                    conn.setInstanceFollowRedirects(true);
                    int code = conn.getResponseCode();
                    if (code != 206 && code != 200) throw new java.io.IOException("HTTP " + code);
                    byte[] buffer = new byte[128 * 1024];
                    long written = 0;
                    long expected = chunk.end - chunk.start;
                    try (var in = conn.getInputStream()) {
                        int read;
                        while ((read = in.read(buffer)) >= 0) {
                            if (cancelled.get()) throw new java.io.IOException("cancelled");
                            raf.write(buffer, 0, read);
                            written += read;
                            chunk.written = written;
                            onProgress.run();
                        }
                    }
                    if (written < expected && code == 206) throw new java.io.IOException("short chunk");
                    chunk.status = "done";
                    chunk.written = expected;
                    onProgress.run();
                    return;
                } catch (Exception error) {
                    attempt++;
                    chunk.written = 0;
                    chunk.status = attempt >= RETRIES ? "failed" : "retry";
                    onProgress.run();
                    try { Thread.sleep(600L * attempt); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
                }
            }
        }

        private void downloadSingle(String url, File target, long knownTotal, Runnable onProgress) throws Exception {
            total = knownTotal;
            message = "Range not supported; downloading a single stream.";
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(30_000);
            conn.setRequestProperty("User-Agent", "ErikrafT-Multi-tool-Desktop/1.0");
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            Chunk single = new Chunk(0, 0, knownTotal > 0 ? knownTotal : 0);
            chunks.clear();
            chunks.add(single);
            single.status = "active";
            long written = 0;
            byte[] buffer = new byte[128 * 1024];
            try (var in = conn.getInputStream(); var out = new java.io.FileOutputStream(target)) {
                int read;
                while ((read = in.read(buffer)) >= 0) {
                    if (cancelled.get()) { message = "Cancelled."; return; }
                    out.write(buffer, 0, read);
                    written += read;
                    single.written = written;
                    single.end = Math.max(single.end, written);
                    if (total > 0) single.end = total;
                    onProgress.run();
                }
            }
            single.status = "done";
            single.end = written;
            saved = target;
            message = "Completed: " + target.getName();
            onProgress.run();
        }

        private void buildChunks(long total, long chunkSize) {
            chunks.clear();
            long start = 0;
            int index = 0;
            while (start < total && index < MAX_CHUNKS) {
                long end = start + Math.min(chunkSize, total - start);
                chunks.add(new Chunk(index++, start, end));
                start = end;
            }
            if (start < total) {
                // Fold the tail into the last chunk to respect the cap.
                Chunk last = chunks.get(chunks.size() - 1);
                chunks.set(chunks.size() - 1, new Chunk(last.index, last.start, total));
            }
        }
    }

    public static long chooseChunkSize(long total) {
        if (total <= 0) return MAX_CHUNK;
        if (total <= MIN_CHUNK) return total;
        if (total <= MAX_CHUNK) return MIN_CHUNK;
        long byCap = total / MAX_CHUNKS + (total % MAX_CHUNKS == 0 ? 0 : 1);
        return Math.max(MAX_CHUNK, byCap);
    }

    record Probe(long total, boolean rangeSupported) {}

    static Probe probe(String url) {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(15_000);
            conn.setRequestProperty("Range", "bytes=0-0");
            conn.setRequestProperty("User-Agent", "ErikrafT-Multi-tool-Desktop/1.0");
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            long total = -1;
            if (code == 206) {
                String contentRange = conn.getHeaderField("Content-Range");
                if (contentRange != null && contentRange.contains("/")) {
                    String tail = contentRange.substring(contentRange.indexOf('/') + 1).trim();
                    if (!tail.equals("*")) total = Long.parseLong(tail);
                }
                return new Probe(total, total > 0);
            }
            total = conn.getContentLengthLong();
            return new Probe(total, false);
        } catch (Exception e) {
            return new Probe(-1, false);
        }
    }

    static String fileName(String url) {
        try {
            String path = URI.create(url).getPath();
            String name = path == null ? "" : path.substring(path.lastIndexOf('/') + 1);
            name = name.replaceAll("[^A-Za-z0-9._-]", "_");
            if (name.isBlank()) name = "download-" + System.currentTimeMillis() + ".bin";
            return name;
        } catch (Exception e) {
            return "download-" + System.currentTimeMillis() + ".bin";
        }
    }

    /** Progress grid: one square per chunk (aggregated above 1024 cells). */
    static final class ProgressGrid extends JComponent {
        interface Model {
            List<Chunk> chunks();
        }

        private Model model = List::of;
        private volatile List<Chunk> chunks = List.of();

        void setModel(Model model) {
            this.model = model;
        }

        void setChunks(List<Chunk> chunks) {
            this.chunks = chunks;
            repaint();
        }

        @Override
        public void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Theme.surfaceHigh());
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            List<Chunk> current = model != null ? model.chunks() : chunks;
            if (current != null && current.size() > 0) {
                int count = current.size();
                int group = Math.max(1, (count + 1023) / 1024);
                int cells = (count + group - 1) / group;
                int cols = Math.max(1, (int) Math.ceil(Math.sqrt(cells)));
                int rows = (cells + cols - 1) / cols;
                int pad = 10;
                int cellSize = Math.max(3, Math.min((getWidth() - pad * 2) / cols, (getHeight() - pad * 2) / rows) - 2);
                for (int cell = 0; cell < cells; cell++) {
                    int x = pad + (cell % cols) * (cellSize + 2);
                    int y = pad + (cell / cols) * (cellSize + 2);
                    String status = aggregate(current, cell * group, Math.min(count, (cell + 1) * group));
                    g2.setColor(colorFor(status));
                    g2.fillRoundRect(x, y, cellSize, cellSize, 3, 3);
                }
            }
            g2.dispose();
        }

        private static String aggregate(List<Chunk> chunks, int from, int to) {
            boolean allDone = true;
            String result = "pending";
            for (int i = from; i < to; i++) {
                String s = chunks.get(i).status;
                if (s.equals("failed")) return "failed";
                if (s.equals("active")) { allDone = false; result = "active"; }
                else if (s.equals("retry")) { allDone = false; result = "retry"; }
                else if (!s.equals("done")) allDone = false;
            }
            return allDone ? "done" : result;
        }

        private static Color colorFor(String status) {
            return switch (status) {
                case "done" -> Theme.NEON_GREEN;
                case "active" -> Theme.accent();
                case "retry" -> Theme.AMBER;
                case "failed" -> Theme.RED;
                default -> Theme.border();
            };
        }
    }
}
