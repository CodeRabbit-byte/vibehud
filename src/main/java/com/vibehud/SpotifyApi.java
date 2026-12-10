package com.vibehud;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Polls the Spotify player state and sends playback controls. */
public class SpotifyApi {
    public record Track(String id, String title, String artist, String album, long durationMs, String artUrl) {
    }

    private static final String BASE = "https://api.spotify.com/v1/me/player";

    private final SpotifyAuth auth;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(10)).build();
    private final ScheduledExecutorService ex = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "VibeHUD-Spotify");
        t.setDaemon(true);
        return t;
    });

    private volatile Track track;
    private volatile boolean playing;
    private volatile long sampleProgress;
    private volatile long sampleAt;
    private String lastId = "";

    public Consumer<Track> onTrackChange = t -> {
    };
    public Consumer<String> onMessage = s -> {
    };

    public SpotifyApi(SpotifyAuth auth) {
        this.auth = auth;
    }

    public void start() {
        ex.scheduleWithFixedDelay(this::poll, 1, 2, TimeUnit.SECONDS);
    }

    public void pollSoon() {
        ex.schedule(this::poll, 450, TimeUnit.MILLISECONDS);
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
        return Math.max(0, Math.min(p, t.durationMs()));
    }

    private void poll() {
        if (!auth.isLoggedIn()) {
            track = null;
            return;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(BASE)).timeout(java.time.Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + auth.token())
                    .GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            int sc = res.statusCode();
            if (sc == 204) {
                track = null;
                playing = false;
                return;
            }
            if (sc == 401) {
                auth.invalidate();
                return;
            }
            if (sc != 200) return;

            JsonObject j = JsonParser.parseString(res.body()).getAsJsonObject();
            JsonElement itemEl = j.get("item");
            if (itemEl == null || itemEl.isJsonNull()) {
                track = null;
                return;
            }
            JsonObject it = itemEl.getAsJsonObject();
            String title = str(it, "name");
            String id = str(it, "id");
            if (id.isEmpty()) id = title;

            String artist = "";
            JsonObject albumObj = null;
            if (it.has("artists") && it.get("artists").isJsonArray()) {
                List<String> names = new ArrayList<>();
                for (JsonElement a : it.getAsJsonArray("artists")) names.add(str(a.getAsJsonObject(), "name"));
                artist = String.join(", ", names);
                if (it.has("album") && it.get("album").isJsonObject()) albumObj = it.getAsJsonObject("album");
            } else if (it.has("show") && it.get("show").isJsonObject()) {
                albumObj = it.getAsJsonObject("show");
                artist = str(albumObj, "name");
            }
            String album = albumObj != null ? str(albumObj, "name") : "";
            String art = "";
            if (albumObj != null && albumObj.has("images") && albumObj.get("images").isJsonArray()) {
                JsonArray imgs = albumObj.getAsJsonArray("images");
                if (imgs.size() > 0) art = str(imgs.get(imgs.size() - 1).getAsJsonObject(), "url");
            }
            long dur = it.has("duration_ms") ? it.get("duration_ms").getAsLong() : 0;
            long prog = j.has("progress_ms") && !j.get("progress_ms").isJsonNull() ? j.get("progress_ms").getAsLong() : 0;

            Track nt = new Track(id, title, artist, album, dur, art);
            sampleProgress = prog;
            sampleAt = System.currentTimeMillis();
            playing = j.has("is_playing") && j.get("is_playing").getAsBoolean();
            track = nt;
            if (!nt.id().equals(lastId)) {
                lastId = nt.id();
                onTrackChange.accept(nt);
            }
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage());
            if (m.contains("invalid_grant")) {
                auth.logout();
                onMessage.accept("Spotify session expired. Run /vibe login again.");
            }
        }
    }

    public void playPause() {
        boolean wasPlaying = playing;
        sampleProgress = progressMs();
        sampleAt = System.currentTimeMillis();
        playing = !wasPlaying;
        send(wasPlaying ? "PUT" : "PUT", wasPlaying ? "/pause" : "/play");
    }

    public void next() {
        send("POST", "/next");
    }

    public void previous() {
        send("POST", "/previous");
    }

    private void send(String method, String path) {
        ex.execute(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(BASE + path)).timeout(java.time.Duration.ofSeconds(15))
                        .header("Authorization", "Bearer " + auth.token())
                        .method(method, HttpRequest.BodyPublishers.noBody())
                        .build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                int sc = res.statusCode();
                if (sc == 403) onMessage.accept("Playback controls need Spotify Premium.");
                else if (sc == 404) onMessage.accept("No active Spotify device. Open Spotify and play something.");
                else if (sc == 401) auth.invalidate();
            } catch (Exception ignored) {
            }
            pollSoon();
        });
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }
}
