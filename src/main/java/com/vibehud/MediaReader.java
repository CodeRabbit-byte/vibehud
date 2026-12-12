package com.vibehud;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.function.Consumer;

/**
 * Reads the Windows "now playing" media session (Spotify app, YouTube in a browser, etc.)
 * through a hidden PowerShell process, and sends play/pause/next/previous back to it.
 */
public class MediaReader {
    public record Track(String id, String title, String artist, String album, long durationMs) {
    }

    private volatile Track track;
    private volatile boolean playing;
    private volatile long sampleProgress;
    private volatile long sampleAt;
    private volatile Process proc;
    private volatile BufferedWriter stdin;
    public volatile String artStatus = "no art received yet";
    private String lastId = "";

    public Consumer<Track> onTrackChange = t -> {
    };
    public Consumer<byte[]> onArt = b -> {
    };
    public Consumer<String> onMessage = s -> {
    };

    public static boolean supported() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    public void start() {
        if (!supported()) return;
        Thread t = new Thread(this::run, "VibeHUD-Media");
        t.setDaemon(true);
        t.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Process p = proc;
            if (p != null) p.destroy();
        }));
    }

    public Track track() {
        return track;
    }

    public boolean isPlaying() {
        return playing;
    }

    public long progressMs() {
        Track t = track;
        if (t == null) return 0;
        long p = sampleProgress;
        if (playing) p += System.currentTimeMillis() - sampleAt;
        if (t.durationMs() > 0) p = Math.min(p, t.durationMs());
        return Math.max(0, p);
    }

    public void playPause() {
        sampleProgress = progressMs();
        sampleAt = System.currentTimeMillis();
        playing = !playing;
        send("playpause");
    }

    public void next() {
        send("next");
    }

    public void previous() {
        send("prev");
    }

    private synchronized void send(String cmd) {
        try {
            BufferedWriter w = stdin;
            if (w != null) {
                w.write(cmd);
                w.newLine();
                w.flush();
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * The real Windows PowerShell, by full path. Launching plain "powershell.exe" lets Windows search the game
     * folder first, so a planted powershell.exe there (from a modpack, say) would run instead.
     */
    private static Path powershellExe() {
        String root = System.getenv("SystemRoot");
        if (root == null || root.isBlank()) root = "C:\\Windows";
        return Path.of(root, "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
    }

    /** The helper script exactly as shipped inside the mod jar. */
    private static byte[] scriptBytes() throws java.io.IOException {
        try (InputStream in = MediaReader.class.getResourceAsStream("/vibehud-media.ps1")) {
            if (in == null) throw new java.io.IOException("helper script missing from the mod jar");
            return in.readAllBytes();
        }
    }

    /**
     * Writes the helper script and checks it byte for byte right before every launch, so a copy that something
     * else edited on disk is never run (the script runs with -ExecutionPolicy Bypass, so this matters).
     */
    private static Path writeVerifiedScript(byte[] expected) throws java.io.IOException {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("vibehud");
        Files.createDirectories(dir);
        Path script = dir.resolve("vibehud-media.ps1");
        Files.write(script, expected);
        if (!java.util.Arrays.equals(Files.readAllBytes(script), expected)) {
            throw new java.io.IOException("helper script was changed on disk; not running it");
        }
        return script;
    }

    private void run() {
        Path exe = powershellExe();
        if (!Files.isRegularFile(exe)) {
            onMessage.accept("Windows PowerShell was not found at " + exe + ".");
            return;
        }
        byte[] expected;
        try {
            expected = scriptBytes();
            // the old version left a copy here; remove it so nothing else runs it by mistake
            Files.deleteIfExists(FabricLoader.getInstance().getConfigDir().resolve("vibehud-media.ps1"));
        } catch (Exception e) {
            onMessage.accept("Could not load the PowerShell helper: " + e.getMessage());
            return;
        }

        long delay = 3000;
        while (true) {
            long startedAt = System.currentTimeMillis();
            try {
                Path script = writeVerifiedScript(expected);
                ProcessBuilder pb = new ProcessBuilder(exe.toString(), "-NoLogo", "-NoProfile", "-NonInteractive",
                        "-ExecutionPolicy", "Bypass", "-File", script.toString());
                pb.redirectError(ProcessBuilder.Redirect.DISCARD);
                Process p = pb.start();
                proc = p;
                stdin = new BufferedWriter(new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8));
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = readBoundedLine(r)) != null) if (!line.isEmpty()) handle(line);
                }
            } catch (Exception e) {
                onMessage.accept("PowerShell media reader failed: " + e.getMessage());
            }
            track = null;
            playing = false;
            // a helper that ran for a while gets a quick restart; one that keeps failing (blocked by antivirus,
            // policy...) is retried less and less often, up to once a minute
            delay = System.currentTimeMillis() - startedAt > 30_000 ? 3000 : Math.min(delay * 2, 60_000);
            try {
                Thread.sleep(delay);
            } catch (InterruptedException ignored) {
                return;
            }
        }
    }

    /** Longest line accepted from the helper: an 8 MB cover in Base64 plus a little JSON. */
    private static final int MAX_LINE = 12 * 1024 * 1024;

    /** Like readLine, but a line longer than MAX_LINE is skipped instead of filling the game's memory. */
    private static String readBoundedLine(BufferedReader r) throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        boolean tooLong = false;
        int c;
        while ((c = r.read()) != -1) {
            if (c == '\n') return tooLong ? "" : sb.toString();
            if (c == '\r') continue;
            if (!tooLong) {
                if (sb.length() >= MAX_LINE) { tooLong = true; sb.setLength(0); sb.trimToSize(); }
                else sb.append((char) c);
            }
        }
        return sb.length() > 0 && !tooLong ? sb.toString() : null;
    }

    private void handle(String line) {
        try {
            JsonObject j = JsonParser.parseString(line).getAsJsonObject();
            String type = str(j, "type");
            if (type.equals("art")) {
                byte[] img = Base64.getDecoder().decode(str(j, "data"));
                artStatus = "received " + img.length + " bytes";
                onArt.accept(img);
                return;
            }
            if (type.equals("dbg")) {
                artStatus = str(j, "msg");
                return;
            }
            if (type.equals("error")) {
                onMessage.accept(str(j, "msg"));
                return;
            }
            if (!j.has("has") || !j.get("has").getAsBoolean() || str(j, "title").isBlank()) {
                track = null;
                playing = false;
                return;
            }
            String[] ta = clean(str(j, "title"), str(j, "artist"), str(j, "app"));
            long dur = j.has("dur") ? j.get("dur").getAsLong() : 0;
            Track nt = new Track(ta[0] + "|" + ta[1], ta[0], ta[1], str(j, "album"), dur);
            sampleProgress = j.has("pos") ? j.get("pos").getAsLong() : 0;
            sampleAt = System.currentTimeMillis();
            playing = j.has("playing") && j.get("playing").getAsBoolean();
            track = nt;
            if (!nt.id().equals(lastId)) {
                lastId = nt.id();
                onTrackChange.accept(nt);
            }
        } catch (Exception ignored) {
        }
    }

    /** Browsers report YouTube titles like "Sia - Snowman (Official Video)"; tidy those for display and lyrics lookup. */
    static String[] clean(String title, String artist, String app) {
        boolean spotify = app.toLowerCase().contains("spotify");
        String t = title.replaceAll("(?i)\\s*[(\\[][^)\\]]*(official|video|lyric|audio|visuali[sz]er|hd|4k|remaster)[^)\\]]*[)\\]]", "").trim();
        String a = artist.replaceAll("(?i)\\s*-\\s*topic$", "").replaceAll("(?i)vevo$", "").trim();
        if (!spotify) {
            int i = t.indexOf(" - ");
            if (i > 0) {
                a = t.substring(0, i).trim();
                t = t.substring(i + 3).trim();
            }
        }
        return new String[]{t, a};
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }
}
