package com.vibehud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

/** Turns the cover image from Windows into a Minecraft texture (square-cropped, max 128px). */
public class AlbumArt {
    private volatile Identifier id;
    private volatile int w = 64, h = 64;
    private int counter = 0;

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
        replace(null, 64, 64);
    }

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

    /** Covers come from whatever app or web page is playing, so treat them as untrusted. */
    private static final int MAX_BYTES = 8 * 1024 * 1024, MAX_SIDE = 4096;

    public void loadBytes(byte[] data) {
        try {
            if (data == null || data.length == 0 || data.length > MAX_BYTES) return;
            BufferedImage src = readBounded(data);
            if (src == null) return;
            int side = Math.min(src.getWidth(), src.getHeight());
            BufferedImage sq = src.getSubimage((src.getWidth() - side) / 2, (src.getHeight() - side) / 2, side, side);
            int out = Math.min(128, side);
            BufferedImage scaled = new BufferedImage(out, out, BufferedImage.TYPE_INT_ARGB);
            var g = scaled.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(sq, 0, 0, out, out, null);
            g.dispose();
            NativeImage img = new NativeImage(out, out, false);
            for (int y = 0; y < out; y++)
                for (int x = 0; x < out; x++)
                    img.setColorArgb(x, y, scaled.getRGB(x, y) | 0xFF000000);
            replace(img, out, out);
        } catch (Exception ignored) {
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
