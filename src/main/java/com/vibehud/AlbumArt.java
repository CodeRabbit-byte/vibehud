package com.vibehud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;

/** Downloads the album cover and registers it as a Minecraft texture. */
public class AlbumArt {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(10)).build();
    private volatile Identifier id;
    private volatile int w = 64, h = 64;
    private int counter = 0;
    private volatile String wanted = "";

    public Identifier id() {
        return id;
    }

    public int width() {
        return w;
    }

    public int height() {
        return h;
    }

    public void load(String url) {
        wanted = url == null ? "" : url;
        if (wanted.isEmpty()) {
            replace(null, 64, 64);
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                HttpResponse<byte[]> res = http.send(
                        HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(15)).GET().build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                BufferedImage bi = ImageIO.read(new ByteArrayInputStream(res.body()));
                if (bi == null || !url.equals(wanted)) return;
                NativeImage img = new NativeImage(bi.getWidth(), bi.getHeight(), false);
                for (int y = 0; y < bi.getHeight(); y++)
                    for (int x = 0; x < bi.getWidth(); x++)
                        img.setColorArgb(x, y, bi.getRGB(x, y) | 0xFF000000);
                replace(img, bi.getWidth(), bi.getHeight());
            } catch (Exception ignored) {
            }
        });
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
