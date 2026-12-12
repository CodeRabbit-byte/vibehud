package com.vibehud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

/** Turns the cover image from Windows into a Minecraft texture (square-cropped, max 128px). */
public class AlbumArt {
    private volatile Identifier id;
    private volatile int w = 64, h = 64;
    private int counter = 0;
    public volatile String status = "none";
    private volatile int accent = 0xFFC832;

    public int accent() {
        return accent;
    }

    private static int pickAccent(BufferedImage im) {
        double hx = 0, hy = 0, ws = 0, sSum = 0;
        for (int y = 0; y < im.getHeight(); y += 2) {
            for (int x = 0; x < im.getWidth(); x += 2) {
                int rgb = im.getRGB(x, y);
                float[] hsb = Color.RGBtoHSB((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, null);
                double wgt = hsb[1] * hsb[2];
                hx += Math.cos(hsb[0] * 2 * Math.PI) * wgt;
                hy += Math.sin(hsb[0] * 2 * Math.PI) * wgt;
                sSum += hsb[1] * wgt;
                ws += wgt;
            }
        }
        if (ws < 5) return 0xF0F0F0;
        double h = Math.atan2(hy, hx) / (2 * Math.PI);
        if (h < 0) h += 1;
        float s = (float) Math.min(1.0, Math.max(0.55, (sSum / ws) * 1.2));
        return Color.HSBtoRGB((float) h, s, 0.95f) & 0xFFFFFF;
    }

    public Identifier id() {
        return id;
    }

    public int width() {
        return w;
    }

    public int height() {
        return h;
    }

    public void clear() {
        accent = 0xFFC832;
        replace(null, 64, 64);
    }

    /** Covers come from whatever app or web page is playing, so treat them as untrusted. */
    private static final int MAX_BYTES = 8 * 1024 * 1024, MAX_SIDE = 4096;

    /**
     * Reads the image size from its header first and refuses anything larger than {@link #MAX_SIDE} on a side,
     * so a tiny file that claims huge dimensions (a "decompression bomb") cannot use up the game's memory.
     */
    private static BufferedImage readBounded(byte[] data) throws java.io.IOException {
        try (javax.imageio.stream.ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            if (in == null) return null;
            java.util.Iterator<javax.imageio.ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return null;
            javax.imageio.ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int iw = reader.getWidth(0), ih = reader.getHeight(0);
                if (iw <= 0 || ih <= 0 || iw > MAX_SIDE || ih > MAX_SIDE) return null;
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    public void loadBytes(byte[] data) {
        try {
            if (data == null || data.length == 0 || data.length > MAX_BYTES) {
                status = "cover refused: empty or over 8 MB";
                return;
            }
            BufferedImage src = readBounded(data);
            if (src == null) {
                status = "cover refused: unreadable, or larger than 4096 px";
                return;
            }
            int side = Math.min(src.getWidth(), src.getHeight());
            BufferedImage sq = src.getSubimage((src.getWidth() - side) / 2, (src.getHeight() - side) / 2, side, side);
            int out = Math.min(128, side);
            BufferedImage scaled = new BufferedImage(out, out, BufferedImage.TYPE_INT_ARGB);
            var g = scaled.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(sq, 0, 0, out, out, null);
            g.dispose();
            accent = pickAccent(scaled);
            NativeImage img = new NativeImage(out, out, false);
            for (int y = 0; y < out; y++)
                for (int x = 0; x < out; x++)
                    img.setColorArgb(x, y, scaled.getRGB(x, y) | 0xFF000000);
            replace(img, out, out);
            status = "loaded " + out + "px";
        } catch (Exception e) {
            status = "decode failed: " + e;
        }
    }

    private void replace(NativeImage img, int iw, int ih) {
        MinecraftClient mc = MinecraftClient.getInstance();
        mc.execute(() -> {
            Identifier old = id;
            if (img != null) {
                Identifier nid = Identifier.of("vibehud", "art/" + (counter++));
                NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> "vibehud_art", img);
                mc.getTextureManager().registerTexture(nid, tex);
                tex.upload();
                id = nid;
                w = iw;
                h = ih;
            } else {
                id = null;
            }
            if (old != null) mc.getTextureManager().destroyTexture(old);
        });
    }
}
