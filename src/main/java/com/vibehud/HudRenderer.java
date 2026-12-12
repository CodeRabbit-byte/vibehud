package com.vibehud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

import java.util.List;

public class HudRenderer {
    private static final int GOLD = 0xFFFFC832;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFB3B3B3;
    private static final int DIM = 0xFF7A7A7A;

    private final Config cfg;
    private final MediaReader api;
    private final LyricsService lyrics;
    private final AlbumArt art;
    public volatile boolean editing = false;
    private static final MediaReader.Track DEMO = new MediaReader.Track("demo", "Snowman", "Sia", "", 171000);

    public HudRenderer(Config cfg, MediaReader api, LyricsService lyrics, AlbumArt art) {
        this.cfg = cfg;
        this.api = api;
        this.lyrics = lyrics;
        this.art = art;
    }

    public void render(DrawContext c, RenderTickCounter tick) {
        MediaReader.Track t = api.track();
        long pos = api.progressMs();
        if (t == null) {
            if (!editing) return;
            t = DEMO;
            pos = 41000;
        }
        int W = c.getScaledWindowWidth();
        int H = c.getScaledWindowHeight();
        if (cfg.lyrics || editing) drawLyrics(c, pos, W, H);
        if (cfg.pill || editing) drawPill(c, t, pos, W);
        if (cfg.card || editing) drawCard(c, t, pos, W, H);
    }

    // hit boxes for the layout editor: {x, y, w, h}
    public int[] cardBounds(int W, int H) {
        return new int[]{W - 172 - 6 + cfg.cardX, H - 46 - 6 + cfg.cardY, 172, 46};
    }

    public int[] pillBounds(int W) {
        int w = Math.min(290, W - 20);
        return new int[]{(W - w) / 2 + cfg.pillX, 6 + cfg.pillY, w, 44};
    }

    public int[] lyricsBounds(int W, int H) {
        return new int[]{(int) (W * 0.06) + cfg.lyricsX, (int) (H * 0.58) + cfg.lyricsY, (int) (W * 0.88), (int) (H * 0.18)};
    }

    // ---------------------------------------------------------------- card (bottom-right)

    private void drawCard(DrawContext c, MediaReader.Track t, long pos, int W, int H) {
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        int w = 172, h = 46;
        int x = W - w - 6 + cfg.cardX, y = H - h - 6 + cfg.cardY;

        rrect(c, x, y, w, h, 3, 0xDD121212);
        drawArt(c, x + 5, y + 5, 36);

        int tx = x + 47, tw = w - 47 - 6;
        c.drawText(tr, tr.trimToWidth(t.title(), tw), tx, y + 6, WHITE, false);
        c.drawText(tr, tr.trimToWidth(t.artist(), tw), tx, y + 17, GRAY, false);

        bar(c, tx, y + 29, tw, 2, pos, t.durationMs(), WHITE);

        String a = fmt(pos), b = fmt(t.durationMs());
        c.drawText(tr, a, tx, y + 35, GRAY, false);
        c.drawText(tr, b, tx + tw - tr.getWidth(b), y + 35, GRAY, false);

        int cx = tx + tw / 2, cy = y + 39;
        iconPrev(c, cx - 16, cy);
        if (api.isPlaying()) iconPause(c, cx, cy);
        else iconPlay(c, cx, cy);
        iconNext(c, cx + 16, cy);
    }

    // ---------------------------------------------------------------- pill (top-center)

    private void drawPill(DrawContext c, MediaReader.Track t, long pos, int W) {
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        int w = Math.min(290, W - 20), h = 44;
        int x = (W - w) / 2 + cfg.pillX, y = 6 + cfg.pillY;

        rrect(c, x - 1, y - 1, w + 2, h + 2, 4, 0x66FFC832);
        rrect(c, x, y, w, h, 4, 0xE6161410);
        drawArt(c, x + 6, y + 6, 24);

        int tx = x + 36, maxX = x + w - 8;
        // title line
        String head = t.artist() + " - " + t.title();
        c.drawText(tr, tr.trimToWidth(head, w - 36 - 34), tx, y + 6, GRAY, false);

        // equalizer
        long now = System.currentTimeMillis();
        for (int i = 0; i < 4; i++) {
            int bh = api.isPlaying() ? 2 + (int) (6 * Math.abs(Math.sin(now / 170.0 + i * 1.7))) : 2;
            int bx = x + w - 20 + i * 3;
            c.fill(bx, y + 14 - bh, bx + 2, y + 14, GOLD);
        }

        // lyric line
        List<LyricsService.Line> L = lyrics.lines();
        int i = L.isEmpty() ? -1 : lyrics.indexAt(pos + cfg.lyricsOffsetMs);
        int ly = y + 18;
        if (i >= 0 && !L.get(i).text().isBlank()) {
            long nextStart = i + 1 < L.size() ? L.get(i + 1).startMs() : 0;
            WordPos wp = wordPos(L.get(i), pos + cfg.lyricsOffsetMs, nextStart);
            int cx = tx;
            for (int k = 0; k < wp.words.length; k++) {
                String word = wp.words[k];
                int ww = tr.getWidth(word);
                if (cx + ww > maxX) break;
                if (k < wp.idx) {
                    c.drawText(tr, word, cx, ly, WHITE, false);
                } else if (k == wp.idx) {
                    c.fill(cx - 2, ly - 1, cx + ww + 2, ly + 9, GOLD);
                    c.drawText(tr, word, cx, ly, 0xFF1A1A1A, false);
                } else {
                    c.drawText(tr, word, cx, ly, DIM, false);
                }
                cx += ww + tr.getWidth(" ");
            }
        } else {
            c.drawText(tr, tr.trimToWidth(t.album(), maxX - tx), tx, ly, DIM, false);
        }

        // progress + times
        int bw = w - 36 - 8;
        bar(c, tx, y + 31, bw, 2, pos, t.durationMs(), GOLD);
        c.drawText(tr, fmt(pos), tx, y + 35, DIM, false);
        String b = fmt(t.durationMs());
        c.drawText(tr, b, tx + bw - tr.getWidth(b), y + 35, DIM, false);
    }

    // ---------------------------------------------------------------- big lyrics on screen

    private void drawLyrics(DrawContext c, long pos, int W, int H) {
        List<LyricsService.Line> L = lyrics.lines();
        float leftX = W * 0.06f + cfg.lyricsX, rightX = W * 0.56f + cfg.lyricsX;
        float upY = H * 0.60f + cfg.lyricsY, lowY = H * 0.70f + cfg.lyricsY;

        if (L.isEmpty()) {
            if (!editing) return;
            drawSung(c, new WordPos(new String[]{"I", "want", "you", "to", "know"}, 4, 0.5f), leftX, upY, 1.5f);
            drawScaled(c, "Can't hold me close, baby", rightX, lowY, 1.2f, 0x99FFFFFF);
            return;
        }
        long p = pos + cfg.lyricsOffsetMs;
        int i = lyrics.indexAt(p);
        if (i < 0) return;

        boolean left = i % 2 == 0;
        if (i + 1 < L.size() && !L.get(i + 1).text().isBlank()) {
            drawScaled(c, L.get(i + 1).text(), left ? rightX : leftX, lowY, 1.2f, 0x99FFFFFF);
        }

        LyricsService.Line cur = L.get(i);
        if (cur.text().isBlank()) return;
        long nextStart = i + 1 < L.size() ? L.get(i + 1).startMs() : 0;
        WordPos wp = wordPos(cur, p, nextStart);
        drawSung(c, wp, left ? leftX : rightX, upY, 1.5f);
    }

    private void drawSung(DrawContext c, WordPos wp, float x, float y, float s) {
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        c.getMatrices().pushMatrix();
        c.getMatrices().translate(x, y);
        c.getMatrices().scale(s, s);
        int cx = 0;
        for (int k = 0; k < wp.idx; k++) {
            String w = wp.words[k] + " ";
            c.drawText(tr, w, cx, 0, WHITE, true);
            cx += tr.getWidth(w);
        }
        String cur = wp.words[wp.idx];
        int shown = Math.min(cur.length(), (int) Math.ceil(wp.frac * cur.length()));
        if (shown > 0) {
            Text part = Text.literal(cur.substring(0, shown)).formatted(Formatting.BOLD);
            c.drawText(tr, part, cx, 0, GOLD, true);
        }
        c.getMatrices().popMatrix();
    }

    private void drawScaled(DrawContext c, String text, float x, float y, float s, int color) {
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        c.getMatrices().pushMatrix();
        c.getMatrices().translate(x, y);
        c.getMatrices().scale(s, s);
        c.drawText(tr, text, 0, 0, color, true);
        c.getMatrices().popMatrix();
    }

    // ---------------------------------------------------------------- word timing

    private record WordPos(String[] words, int idx, float frac) {
    }

    /** Line-synced lyrics only give line starts, so words are spread across the line by length. */
    private WordPos wordPos(LyricsService.Line line, long pos, long nextStart) {
        String[] words = line.text().trim().split("\\s+");
        long end = nextStart > line.startMs() ? nextStart : line.startMs() + 4000;
        long window = Math.max(600, Math.min((long) ((end - line.startMs()) * 0.85), 7000));
        float p = Math.max(0f, Math.min(1f, (pos - line.startMs()) / (float) window));
        int total = 0;
        for (String w : words) total += w.length() + 1;
        float target = p * total;
        int acc = 0;
        for (int i = 0; i < words.length; i++) {
            int wl = words[i].length() + 1;
            if (target <= acc + wl || i == words.length - 1) {
                return new WordPos(words, i, Math.max(0f, Math.min(1f, (target - acc) / wl)));
            }
            acc += wl;
        }
        return new WordPos(words, 0, 0f);
    }

    // ---------------------------------------------------------------- drawing helpers

    private void drawArt(DrawContext c, int x, int y, int size) {
        Identifier id = art.id();
        if (id == null) {
            rrect(c, x, y, size, size, 2, 0xFF2A2A2A);
            c.fill(x + size / 2 - 1, y + size / 4, x + size / 2 + 1, y + size * 3 / 4, GOLD);
            return;
        }
        c.drawTexture(RenderPipelines.GUI_TEXTURED, id, x, y, 0f, 0f, size, size,
                art.width(), art.height(), art.width(), art.height());
    }

    private void bar(DrawContext c, int x, int y, int w, int h, long pos, long dur, int color) {
        c.fill(x, y, x + w, y + h, 0xFF3A3A3A);
        if (dur > 0) {
            int fw = (int) (w * Math.min(1.0, pos / (double) dur));
            c.fill(x, y, x + fw, y + h, color);
        }
    }

    private void rrect(DrawContext c, int x, int y, int w, int h, int r, int color) {
        c.fill(x, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.ceil(r - Math.sqrt(r * r - dy * dy));
            c.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
            c.fill(x + inset, y + h - 1 - i, x + w - inset, y + h - i, color);
        }
    }

    private void iconPause(DrawContext c, int cx, int cy) {
        c.fill(cx - 3, cy - 3, cx - 1, cy + 4, WHITE);
        c.fill(cx + 1, cy - 3, cx + 3, cy + 4, WHITE);
    }

    private void iconPlay(DrawContext c, int cx, int cy) {
        for (int i = 0; i < 7; i++) {
            int len = 4 - Math.abs(i - 3);
            c.fill(cx - 2, cy - 3 + i, cx - 2 + len, cy - 2 + i, WHITE);
        }
    }

    private void iconNext(DrawContext c, int cx, int cy) {
        for (int i = 0; i < 7; i++) {
            int len = 4 - Math.abs(i - 3);
            c.fill(cx - 3, cy - 3 + i, cx - 3 + len, cy - 2 + i, WHITE);
        }
        c.fill(cx + 2, cy - 3, cx + 4, cy + 4, WHITE);
    }

    private void iconPrev(DrawContext c, int cx, int cy) {
        for (int i = 0; i < 7; i++) {
            int len = 4 - Math.abs(i - 3);
            c.fill(cx + 3 - len, cy - 3 + i, cx + 3, cy - 2 + i, WHITE);
        }
        c.fill(cx - 4, cy - 3, cx - 2, cy + 4, WHITE);
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms) / 1000;
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }
}
