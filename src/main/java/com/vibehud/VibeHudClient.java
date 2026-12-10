package com.vibehud;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.net.URI;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class VibeHudClient implements ClientModInitializer {
    public static final String ID = "vibehud";

    private static Config cfg;
    private static SpotifyAuth auth;
    private static SpotifyApi api;
    private static LyricsService lyrics;
    private static AlbumArt art;

    private static long lastMsgAt = 0;
    private static String lastMsg = "";

    @Override
    public void onInitializeClient() {
        cfg = Config.load();
        auth = new SpotifyAuth(cfg);
        api = new SpotifyApi(auth);
        lyrics = new LyricsService();
        art = new AlbumArt();

        api.onTrackChange = t -> {
            art.load(t.artUrl());
            lyrics.load(t);
        };
        api.onMessage = VibeHudClient::chatThrottled;
        api.start();

        // HUD
        HudRenderer renderer = new HudRenderer(cfg, api, lyrics, art);
        HudElementRegistry.attachElementAfter(VanillaHudElements.SUBTITLES,
                Identifier.of(ID, "hud"), (ctx, tick) -> renderer.render(ctx, tick));

        // Keybinds
        KeyBinding.Category cat = KeyBinding.Category.create(Identifier.of(ID, "keys"));
        KeyBinding kPlay = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.vibehud.playpause", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_BACKSLASH, cat));
        KeyBinding kNext = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.vibehud.next", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_BRACKET, cat));
        KeyBinding kPrev = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.vibehud.prev", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_BRACKET, cat));
        KeyBinding kToggle = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.vibehud.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, cat));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (kPlay.wasPressed()) api.playPause();
            while (kNext.wasPressed()) api.next();
            while (kPrev.wasPressed()) api.previous();
            while (kToggle.wasPressed()) {
                boolean on = !(cfg.card || cfg.pill || cfg.lyrics);
                cfg.card = on;
                cfg.pill = on;
                cfg.lyrics = on;
                cfg.save();
            }
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> {
            if (!auth.isLoggedIn()) chat("Not connected to Spotify. Type /vibe help to get started.");
        });

        registerCommands();
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(literal("vibe")
                        .then(literal("help").executes(ctx -> {
                            var s = ctx.getSource();
                            s.sendFeedback(Text.literal("VibeHUD setup:").formatted(Formatting.GREEN));
                            s.sendFeedback(Text.literal("1. Create an app at developer.spotify.com/dashboard"));
                            s.sendFeedback(Text.literal("2. Redirect URI: " + SpotifyAuth.REDIRECT));
                            s.sendFeedback(Text.literal("3. /vibe clientid <your client id>"));
                            s.sendFeedback(Text.literal("4. /vibe login  (click the link)"));
                            s.sendFeedback(Text.literal("Other: /vibe card|pill|lyrics, /vibe offset <ms>, /vibe logout"));
                            s.sendFeedback(Text.literal("Keys: \\ play/pause, ] next, [ previous (rebindable)"));
                            return 1;
                        }))
                        .then(literal("clientid").then(argument("id", StringArgumentType.word()).executes(ctx -> {
                            cfg.clientId = StringArgumentType.getString(ctx, "id").trim();
                            cfg.save();
                            ctx.getSource().sendFeedback(Text.literal("Client ID saved. Now run /vibe login"));
                            return 1;
                        })))
                        .then(literal("login").executes(ctx -> {
                            if (cfg.clientId == null || cfg.clientId.isEmpty()) {
                                ctx.getSource().sendFeedback(Text.literal("Set your client ID first: /vibe clientid <id>")
                                        .formatted(Formatting.RED));
                                return 0;
                            }
                            try {
                                String url = auth.beginLogin(msg -> {
                                    chat(msg);
                                    api.pollSoon();
                                });
                                Text link = Text.literal("[Click here to log in to Spotify]").setStyle(Style.EMPTY
                                        .withClickEvent(new ClickEvent.OpenUrl(URI.create(url)))
                                        .withUnderline(true)
                                        .withColor(Formatting.GREEN));
                                ctx.getSource().sendFeedback(link);
                            } catch (Exception e) {
                                ctx.getSource().sendFeedback(Text.literal("Could not start login: " + e.getMessage())
                                        .formatted(Formatting.RED));
                            }
                            return 1;
                        }))
                        .then(literal("logout").executes(ctx -> {
                            auth.logout();
                            ctx.getSource().sendFeedback(Text.literal("Logged out of Spotify."));
                            return 1;
                        }))
                        .then(literal("card").executes(ctx -> {
                            cfg.card = !cfg.card;
                            cfg.save();
                            ctx.getSource().sendFeedback(Text.literal("Card: " + (cfg.card ? "on" : "off")));
                            return 1;
                        }))
                        .then(literal("pill").executes(ctx -> {
                            cfg.pill = !cfg.pill;
                            cfg.save();
                            ctx.getSource().sendFeedback(Text.literal("Top pill: " + (cfg.pill ? "on" : "off")));
                            return 1;
                        }))
                        .then(literal("lyrics").executes(ctx -> {
                            cfg.lyrics = !cfg.lyrics;
                            cfg.save();
                            ctx.getSource().sendFeedback(Text.literal("On-screen lyrics: " + (cfg.lyrics ? "on" : "off")));
                            return 1;
                        }))
                        .then(literal("offset").then(argument("ms", IntegerArgumentType.integer(-5000, 5000)).executes(ctx -> {
                            cfg.lyricsOffsetMs = IntegerArgumentType.getInteger(ctx, "ms");
                            cfg.save();
                            ctx.getSource().sendFeedback(Text.literal("Lyrics offset: " + cfg.lyricsOffsetMs + " ms"));
                            return 1;
                        })))));
    }

    private static void chatThrottled(String msg) {
        long now = System.currentTimeMillis();
        if (msg.equals(lastMsg) && now - lastMsgAt < 30_000) return;
        lastMsg = msg;
        lastMsgAt = now;
        chat(msg);
    }

    public static void chat(String msg) {
        MinecraftClient mc = MinecraftClient.getInstance();
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.sendMessage(Text.literal("[VibeHUD] ").formatted(Formatting.GREEN)
                        .append(Text.literal(msg).formatted(Formatting.WHITE)), false);
            }
        });
    }
}
