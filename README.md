# VibeHUD (Minecraft 1.21.11, Fabric, client-side)

Spotify now-playing card (bottom right), top-center pill with the live lyric line + highlighted word,
and big on-screen lyrics that reveal word by word. Lyrics come from LRCLIB (free, no key).

## Build
Option A (no setup): push this folder to a GitHub repo -> Actions tab -> "build" -> download the `vibehud-jar` artifact.
Option B (local): install JDK 21 + Gradle 9.2+, then run `gradle build`. Jar: `build/libs/vibehud-1.0.0.jar`.
Put the jar in `.minecraft/mods` next to Fabric API.

## Spotify setup (one time)
1. https://developer.spotify.com/dashboard -> Create app, tick "Web API".
2. Add redirect URI exactly: `http://127.0.0.1:8888/callback`
3. In game: `/vibe clientid <Client ID>` then `/vibe login` and click the link.
4. Play something in the Spotify app (any device). The HUD appears.

## Controls
`\` play/pause, `]` next, `[` previous (rebind in Controls -> VibeHUD).
Commands: `/vibe card`, `/vibe pill`, `/vibe lyrics`, `/vibe offset <ms>` (fix lyric timing), `/vibe logout`.
Playback controls need Spotify Premium; the HUD itself works on free accounts.

## Security / privacy
- Your Spotify login token is only sent to Spotify (`accounts.spotify.com`, `api.spotify.com`). It is saved in
  plain text in `config/vibehud.json`, like most mods do: don't share that file.
- To find lyrics, the song title, artist and album are sent to LRCLIB (`lrclib.net`). Album covers come from the
  image address Spotify gives.
- Login hardening: the login link carries an OAuth `state` value and the local login page (`127.0.0.1:8888`)
  ignores any request without it, so another web page cannot finish or cancel your login; text on that page is
  HTML-escaped and scripts are blocked; the login page closes itself after 5 minutes. All network calls time out
  (10 s to connect, 15 s per request) so a stuck connection can't freeze the HUD.
