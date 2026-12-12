# VibeHUD (Minecraft 1.21.11, Fabric, client-side, Windows)

Shows whatever Windows says is playing (Spotify app, YouTube in Chrome/Edge/Brave, most players):
bottom-right card, top-center pill with the live lyric line, and big word-by-word lyrics.
No login or API key. A hidden PowerShell process reads the Windows media session
(the same info as the volume flyout). Lyrics come from LRCLIB.

## Build
Push this folder to GitHub -> Actions -> "build" -> download the `vibehud-jar` artifact.
Or locally: JDK 21 + Gradle 9.2+, `gradle build`, jar in `build/libs/`.
Put the jar in `.minecraft/mods` with Fabric API.

## Use
Play something, then check `/vibe now`.
Keys: `\` play/pause, `]` next, `[` previous (Controls -> VibeHUD).
`/vibe move` drag the HUD parts (R reset, Esc save). `/vibe card|pill|lyrics` toggle. `/vibe offset <ms>` fix lyric timing.

Lyrics hang in the world around you (first and third person, blocks hide them); `/vibe orbit` switches back to flat on-screen lyrics, `/vibe fx` toggles particles/glow. Colours come from the album cover; keywords (love, fire, snow, rain, star, night...) trigger matching effects. Open chat or your inventory to click the card's prev / pause / next buttons.
`/vibe now` shows what is detected and why cover art may be missing.

## Security / privacy
- What it reads: the Windows "now playing" info for every app that plays media (Spotify, browser tabs such as
  YouTube, other players): title, artist, album, cover, position. That is the same info the Windows volume pop-up shows.
- What leaves your PC: only the title, artist and album, sent to LRCLIB (`lrclib.net`) to find lyrics. Nothing
  else goes anywhere, and nothing is sent to Minecraft servers. No login, no tokens.
- The PowerShell helper (`vibehud-media.ps1`) only reads the media session and sends play/pause/next/previous.
  It has no network access and writes no files. The mod starts it only from Windows' own folder
  (`%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe`, never a `powershell.exe` found elsewhere)
  and rewrites and byte-checks the script in `config/vibehud/` right before every launch, so an edited copy
  is never run. If PowerShell keeps failing it backs off to one retry a minute.
- Album covers can come from web pages, so they are capped at every step: the helper refuses covers over
  8 MB, the mod ignores any helper line over 12 MB, and images are size-checked before decoding (max 4096 px).
- The in-world lyrics only look at your camera and do a local block check; nothing is sent to the server.
- Network calls time out (10 s to connect, 15 s per request).
- Upgrading from 1.0.0: the old Spotify login token is removed from `config/vibehud.json` on first start.
