<!--suppress ALL -->

<h1 align="center">Halcyon</h1>

<p align="center">
  <b>An Android Music Player Inspired by MIUI / HyperOS</b>
</p>

<p align="center">
  <a href="https://github.com/Kifranei/Halcyon/releases"><img src="https://img.shields.io/github/v/release/Kifranei/Halcyon?style=flat&color=6750A4" alt="Version"></a>
  <a href="https://github.com/Kifranei/Halcyon/releases"><img src="https://img.shields.io/github/downloads/Kifranei/Halcyon/total?style=flat&color=orange" alt="Downloads"></a>
  <a href="https://github.com/Kifranei/Halcyon/commits"><img src="https://img.shields.io/github/last-commit/Kifranei/Halcyon?style=flat" alt="Last Commit"></a>
  <a href="README.md"><img src="https://img.shields.io/badge/Document-Chinese-red.svg" alt="CN"></a>
</p>

<p align="center">
  <a href="https://qm.qq.com/q/6MHSXRrjTq"><img src="https://img.shields.io/badge/QQ交流群-0084FF?style=flat&logo=qq&logoColor=white" alt="QQ Group"></a>
  <a href="https://t.me/HalcyonPlayer"><img src="https://img.shields.io/badge/Telegram-0084FF?style=flat&logo=telegram&logoColor=white" alt="Telegram"></a>
</p>

<p align="center">
  <b>Local Music · Online Libraries · Dynamic Player UI · Word-by-Word Lyrics · Floating Lyrics · Status Bar Lyrics · Multilingual UI</b>
</p>

---

## ✨ Overview

**Halcyon** is an Android local music player built with **Jetpack Compose, Miuix, and AndroidX Media3**.

Local music and lyrics first: MIUI / HyperOS-style UI, word-by-word lyrics, floating and status-bar lyrics, dynamic covers, in-app equalizer, Monet color, online lyric matching, WebDAV / Navidrome / Emby remote libraries, online music accounts and source plugins, Last.fm history, library analytics, full backup, and a customizable player.

---

## 🚀 Features

### ☁️ Online Music Account

- Sign in to an online music account from the library-source settings: liked songs become the library, account playlists appear under Playlists, and listening history can merge into Recently Played.
- Separate playback and download quality, a playback cache (replaying a song does not download it again; clearable in Maintenance), and downloads that embed full tags, lyrics, artwork, and translation / transliteration.
- Online MV playback with quality switching, comments with likes and replies, and online artist images, biographies, and album introductions.
- Credentials are encrypted with Android Keystore and excluded from backups; available content depends on account and region permissions.

### 🎵 Library & Playlists

- Local MediaStore and custom folder scanning, browsable by album, artist, folder, genre, year, composer, and lyricist. Two-stage scan: Stage 1 shows songs and covers in seconds, Stage 2 fills in deep tags in the background. Pull-to-refresh and folder-linked rescan supported.
- Optional full-tag search on first scan: composer, lyricist, comments, aliases, and custom tags; the faster basic scan covers title, artist, album, and other core metadata.
- Library source switches between Local, online account, Navidrome, OpenSubsonic, Emby, and WebDAV — switching refreshes the library without leftovers.
- Dedicated library search: song, album, artist, lyric, duplicates, and full-tag search, with history, multi-select, and range selection.
- Local playlists, favorites, five-star songs, import / export, desktop shortcuts, drag sorting.
- Playlist and folder-playlist pages have their own rating / favorite filters. List, two-/multi-column, and grid layouts with pinch-to-switch that keeps position.
- Albums group by album name plus album artist, so same-name albums from different artists stay separate.
- Artist matching: custom artist folders with image and video backgrounds; custom artist splitters (`/`, `;`, `&`, `、`) for collaboration tracks; bios from Wikipedia, Last.fm and more; selectable image source and priority; Cloudflare challenge Sheet.
- Artist artwork priority: custom assets > sole/collaborative album artist > sole/collaborative song artist. Multi-cover carousel, MP4/MKV/WebM/MOV video backgrounds, video first when both exist.
- Album detail pages have an editable introduction, fetched online per source. Local albums prefer `<review>` in a neighboring `album.nfo`; if the folder isn't writable it stays in-app.
- Library analytics: listening calendar, play-count and duration rankings, format and quality distribution.
- Play-count thresholds (percentage and elapsed time) are configurable; long-press a chart entry for its tracks.
- Last.fm authorization, full-history sync, auto scrobble, and Local / Last.fm / merged history views. Records delete individually; cached Last.fm entries can be hidden locally. Credentials are Keystore-encrypted and excluded from backups.
- Analytics are cached and prewarmed after scanning, so the stats page opens fast on large libraries.

### 🖼 Player UI & Dynamic Covers

- Selectable landscape playback styles, independent status/navigation-bar visibility with optional reserved space — phones, tablets, car displays, ultra-wide.
- New installs default to the non-immersive rounded-cover player; non-square artwork rounds at its actual bounds.
- Dynamic video covers matched by song, album, or global fallback.
- Custom artist cover folders, multi-cover carousel, full-screen gallery preview with swipe, save/share pill bar, and 3-column thumbnail drawer.
- Local MP4/MKV/WebM/MOV artist videos as dynamic backgrounds — video first when both exist; the full-screen preview leads with it (`1/xxx`).
- Static artwork order: custom asset > sole/collaborative album artist > sole/collaborative song artist.
- Apple Music immersive player has a 1:1 square-cover toggle; MV immersive lyrics hides system bars on entry.
- Global custom wallpapers, launch posters, custom Hi-Res badges, player button outlines.
- Beautiful Lyrics-style dynamic backgrounds on the lyrics page, tablet landscape player, and landscape cover page — speed, blur, brightness adjustable.
- Compose lyrics page: Apple Music-style dynamic background, word-lift animation, smooth relayout, consistent transitions between immersive lyrics and player.
- Apple Music flow has its own speed control. The current track's flow can extend across Home, Library, and list pages, sharing coordinates and animation with the player.
- Monet dynamic color from the system wallpaper or the current cover.
- Hi-Res / MQ badge on the non-immersive player cover.
- Pull-down dismissal, dynamic and blurred backgrounds, cover swipe-to-skip, landscape queue covers; tablet landscape docks show the current lyric; bottom dock in normal, floating, or Liquid Glass style with tunable parameters.
- Progress styles: glow, waveform, segmented ticks; visualizers: flowing curve and RawS mirrored spectrum. Quality, audio details, ReplayGain, and output-device capsules are separately configurable.
- Local and online MVs side by side: local MP4/MKV/WebM/MOV play muted in sync on the player or with audio on the detail page; online MV entries open in the built-in player or externally.
- Local MVs open straight into landscape with PiP, a glowing progress bar, screenshot sharing, a translucent caption panel, draggable/lockable captions, KTV lyrics, accompaniment test, and LunaBeat `mv_offsets.json` offsets.
- New installs get Apple Music background motion, button outlines, total-duration display, and silent MV sync by default; existing settings are kept on upgrade.
- Long-press artwork for the original cover — double-tap zoom, pan, share, save.
- Artwork resolves per track, not just per album: the current song's cover and palette stay consistent in the player, MiniPlayer, sheets, notification, and lock screen.

### 🎤 Lyrics

- Supports LRC, Enhanced LRC, ELRC, TTML, AMLL TTML, and Lyricify lyric parsing.
- Supports word-by-word lyrics, line-timed TTML, translations, romanization / phonetics, background vocals, TTML duets, and ELRC V1/V2 duet tags.
- The lyric-page more menu moves font-size, scale, and perspective sliders into a secondary "Lyric style" page.
- Reads embedded lyrics and external `.lrc`, `.ttml`, `.elrc` files by name.
- Online lyric matching for local songs: **Lyrico Plugin API 5** compatible, batch import/delete from zip bundles, concurrent multi-source search, match scoring, album-art preview, per-plugin settings; results write back to embedded tags (`TTMLLYRIC`, `USLT`, …) or export as `.lrc` / `.ttml`.
- LunaBeat TTML Hub source for high-precision beat-timed TTML; Lyrico matches show artwork.
- Floating desktop lyrics, status-bar lyrics, notification lyrics, lyric barrage, HyperOS Super Island / Focus Notification lyrics, SuperLyricApi, Lyric Getter API.
- Long status-bar lyrics loop continuously with a gap.
- Lyricist/composer credit lines (including short `词` / `曲` forms) can be hidden; MV caption translations have their own switch.
- Lyric sharing cards: Apple Music sticker style with a flowing frosted chin; font import and system-font picker, lyric offset, tap-to-seek, secondary-line options.
- Mini lyrics have their own scale, size, spacing, and alignment. Lyric taps seek to an exact word or continuous timestamp, with an optional expanding outline.
- A template can print title, artist, and album before the first lyric. Paused playback can highlight only the current line; immersive lyric-area swipe-to-skip is a separate switch.
- Full-screen lyric timing editor: line/word timing, fixed transport, undo/redo, V1/V2/V1000 vocal roles, translation, romanization, `x-bg` backing vocals, embed or export LRC / ELRC / TTML.

### 🌐 WebDAV, Navidrome, Emby & Online Sources

- WebDAV remote libraries: connection test, Digest auth, remote browsing and playback.
- Navidrome / Subsonic and Emby entries with the same directory-browsing style as WebDAV.
- Navidrome / Emby support paged loading and whole-library caching; Navidrome libraries over 500 tracks keep paging.
- Import your own online source plugins (none bundled) for online search, playback, cover/lyric fetching, and local download.
- Search sources come from each plugin's declared platforms; import plugins from files, links, or repositories.
- Account-source plugins (Source Plugin API v1): JavaScript in a QuickJS sandbox with cookie, QR, or anonymous sign-in. Signed in, a plugin is a full library source — favorites and playlist sync, search, playback, lyrics, recent plays, daily recommendations, comments, MVs. Contract template plus Kuwo, Kugou, QQ Music, Migu, Soda reference implementations in `plugins/` ([halcyon-online-plugin](https://github.com/Kifranei/halcyon-online-plugin)).
- LAN Web Music Service Beta: browse, play, and upload from a browser on a trusted LAN. No password yet — don't expose it on public networks or forwarded ports.

### 🎚 Audio Effects, Decoding, Tags & Quality

- Built-in 10-band parametric equalizer, independent of the system equalizer; bass-boost and virtualization follow device capability.
- Overall post-effects gain with a clipping-risk warning on positive peaks.
- Native Oboe output and USB DAC exclusive mode; crossfade curves: constant loudness, linear, smooth, keep volume.
- The player shows live audio details — source, actual pipeline, resampling, output device. Crossfade hands the next track's UI over early while keeping pause semantics.
- Tag reading goes through lyrico-audiotag: artwork, basic metadata, embedded lyrics, multi-value tags.
- Card-based tag editor: basic metadata, track details, creative credits, lyrics, artwork, star ratings.
- System, FFmpeg, and Auto decoding modes for wider ALAC / AAC / M4A compatibility.
- ReplayGain, shuffle-queue restore, quality badges, hi-res detection up to 24-bit / 96 kHz.
- Reads embedded source-info tags and jumps to matching song, album, artist, and MV pages; link templates can be web, app, or custom.
- Local audio tools: format conversion, multi-stream export, CUE splitting; built-in spectrum viewer, or hand off to Aspect Pro, Kaspek, Salt Audio Analyzer.
- Casting page unifies system output, Chromecast, and DLNA MediaRenderer; DLNA streams via the in-app LAN media service.

### 🎨 UI & Integrations

- Miuix 0.9.5-rc04 MIUI / HyperOS-style UI; 1.3.1 moves further toward OS4: floating bottom navigation, compact MiniPlayer, blur / Liquid Glass components, progressive-blur top bars, floating glass buttons, Liquid Glass dialogs, neutral white glass filter pills. Bottom dock comes in normal, floating, and iOS-style Liquid Glass; fixed pages swipe-switch; the search bar can merge into the dock so the collapsed MiniPlayer fills with lyrics; launch screen stays dark under a dark theme.
- 10 UI languages (Turkish and Arabic added, full RTL), in-app switching. Inter Bold for UI and Latin lyrics, MiSans Bold CJK fallback. Font sizing, UI scaling, GitHub update page, app log, full backup/restore, Prism Music history export; log export bundles device properties, `getprop`, readable `build.prop`.
- Backups include artist/album pins and display settings; WebDAV warns about newer cloud backups, and default restore categories are presettable.
- App icons, long-press launcher shortcuts, home-category shortcuts, compact/expanded widgets. Widgets keep artwork across restarts, blur a cover-derived background, show live time and controls, and offer a compatibility layout for grids that crop the play button.
- Song info, tag editing, lyric timing tools, external tag-editor adaptation, generic AI song interpretation.
- Player and list action menus reorder or hide separately; notification-to-player and search-result queueing are configurable too.
- MediaSession custom commands put favorite and playback-mode buttons in notifications / control centers; Bluetooth disconnect can pause and reconnect can resume, per settings.

### 🤖 AI & MCP

- AI song interpretation uses a generic provider config — DeepSeek and Anthropic protocols built in, custom Base URL / models, one-click model list fetch. The listening assistant builds playlists and answers preference questions from your local library; read-only, it never deletes or modifies files.
- The Home AI assistant entry is on by default and shows the real library track count; can be turned off in Settings.
- MCP server (official Kotlin SDK, Ktor CIO, Streamable HTTP) lets Claude Desktop and other MCP hosts control playback.
- Enable it from Settings → MCP server, then connect to `http://<device-ip>:8384/mcp`.
- Available tools: `play_song`, `search_music`, `get_now_playing`, `skip_next`, `skip_previous`, `toggle_play_pause`, `toggle_shuffle`, `seek_to`, `get_queue`, and `get_library_stats`.
- Available read-only resources: `halcyon://playback/current` and `halcyon://library/stats`.
- The MCP server runs as an Android Foreground Service and stops when the setting is turned off.

---

## 📱 Requirements

| Item | Requirement                                                             |
|:--|:------------------------------------------------------------------------|
| Android Version | Android 11 / API 30 or higher                                           |
| Target SDK | Android 17 / API 37                                                     |
| Supported ABIs | `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`, `Universal`              |
| Network | Required for WebDAV, online sources, and online lyrics                  |
| Video Permission | Android 13+ may require video media permission for dynamic video covers |
| Overlay Permission | Required when using floating lyrics                                     |
| Notification Permission | Required on Android 13 and above                                        |

---

## 📦 Download

Download the latest version from [Releases](https://github.com/Kifranei/Halcyon/releases).

Recommended first-time setup:

1. Install Halcyon.
2. Grant music file access permission and choose a scanning mode (media library scanning or custom folder scanning).
3. Ready to use once scanning finishes; floating and status-bar lyrics live in Settings.
4. Configure WebDAV / Navidrome / Emby yourself for a remote library.
---

## 🖼 Dynamic Video Covers

Dynamic video covers are used in the playback page cover area. Album-level configuration is recommended:

```text
Music/
├── Album Name.mp4
├── Song A.flac
├── Song B.flac
└── Song C.flac
```

or
```text
Music/Album Name Folder/
├── cover.mp4
├── Song A.flac
├── Song B.flac
└── Song C.flac
```

All songs in the same album can share the same video, avoiding duplicate video files for each song.

Centralized management is supported:

```text
Movies/Halcyon/DynamicCovers/
├── Album/
│   └── Album Name.mp4
├── Song/
│   └── Artist - Title.mp4
└── cover.mp4
```

Single-file configuration is also supported:
```text
Music/Song File Name.m4a
Music/Song File Name.mp4
```

Matching order: the song's folder → DynamicCovers song/album videos → global fallback.

---

## 🎬 Local MVs, Online MVs, and Subtitle Offsets

### Recommended: dedicated MV folders

Pick one or more MV-only folders in **Settings → Appearance → MV folders**. They support:

- Containers: `.mp4`, `.mkv`, `.webm`, and `.mov`.
- Names: `Artist - Title`, `Artist-Title`, `Title - Artist`, or the audio file's base name.
- For multi-artist tags, both the full artist string and the first split artist are tried.
- Plain names and names ending in `_MV` or `-MV` are accepted.

Example:

```text
Movies/My Music Videos/
├── Charlie Puth - Attention.mkv
├── Charlie Puth-We Don't Talk Anymore.mp4
├── See You Again - Wiz Khalifa.webm
└── 01 One Call Away-MV.mov
```

### Store an MV beside its song

To keep dynamic covers from being misread as MVs, an MV beside a song or in a legacy `DynamicCovers` folder must end in `_MV` or `-MV`:

```text
Music/Nine Track Mind/
├── 01 One Call Away.flac
├── 01 One Call Away_MV.mkv
├── 02 Dangerously.flac
└── Charlie Puth - Dangerously-MV.mp4
```

Lookup priority: dedicated MV folders → the song's folder → legacy dynamic-cover folders. Ambient covers stay MP4-only, so an MKV MV never shows up as a looping cover.

The player detail page lists them separately:

- **MV section → Local MV** — thumbnail and duration, plays with audio in the built-in player.
- **Online MV** — shown when the song has online MV info; built-in playback (quality switching) or external open.

When both exist, each stays in its own section; an online MV neither replaces the local MV nor joins silent sync.

### LunaBeat MV offsets

LunaBeat's `mv_offsets.json` is supported — put it beside a local MV or import via **Settings → Library → Tags & scraping → LunaBeat MV offsets**:

```json
{
  "offsets": {
    "Charlie Puth - Attention.mkv": 1.25,
    "01 One Call Away_MV.mp4": -0.4
  }
}
```

Keys are full MV file names, values are seconds. Positive delays captions/lyrics, negative brings them earlier. Imports apply to detail-page MVs and landscape player MVs alike.

> MKV, WebM, and MOV are containers — recognizing the file doesn't mean the device can decode what's inside. Common 8-bit H.264, H.265, and VP9 usually play; H.264 High 10, some HEVC Main 10, and TrueHD need hardware support. There's no FFmpeg software-video fallback, so unsupported streams fail.

---

## 🛠 Build

```bash
git clone https://github.com/Kifranei/Halcyon.git
cd Halcyon
./gradlew :app:assembleDebug -PellaAbi=arm64-v8a
```

Windows PowerShell:

```powershell
git clone https://github.com/Kifranei/Halcyon.git
cd Halcyon
.\gradlew.bat :app:assembleDebug -PellaAbi=arm64-v8a
```

Release builds prioritize the following environment variables:

```bash
RELEASE_STORE_FILE
RELEASE_STORE_PASSWORD
RELEASE_KEY_ALIAS
RELEASE_KEY_PASSWORD
```

Without them the build uses `release.jks` in the project root. No usable release keystore means local release builds fail; in CI, or with `ALLOW_DEBUG_SIGNED_RELEASE=true` set, it falls back to the debug key so Actions can ship installable APKs.

Use `assembleDebug` for daily development; `fastRelease` / release builds are for shipping only. Native libraries come from prebuilt `.so` files — rerun the matching scripts only when updating FFmpeg or lyrico-audiotag. Push releases to both GitHub and GitLab.

---

## 🎧 Native Libraries

Prebuilt FFmpeg and lyrico-audiotag native libraries are located at:

```text
ffmpeg-decoder/src/main/jniLibs/arm64-v8a/libffmpegJNI.so
lyrico-audiotag/src/main/jniLibs/arm64-v8a/liblyrico_taglib.so
```

Restore FFmpeg prebuilt inputs after a fresh clone:

```powershell
.\scripts\download_ffmpeg_prebuilt.ps1
```

Update FFmpeg native outputs on Windows:

```powershell
.\build_ffmpeg.ps1
```

Update the lyrico-audiotag / TagLib native output:

```powershell
.\build_lyrico_taglib.ps1
```

`assembleDebug` doesn't rebuild native code. Before releasing, check the APK has the arm64-v8a `.so` files; routine builds don't need the full FFmpeg source.

`liblyrico_taglib.so` is lyrico-audiotag's native tag read/write output.

---

## 👥 Credits

- **BetterLyrics** — Visual reference for blurred cover backgrounds and lyric display.
- **Beautiful Lyrics** — Reference for dynamic backgrounds, fullscreen lyrics, and lyric visual experience.
- **LySy** — Interaction and timeline-algorithm reference for the built-in native Kotlin / Compose lyric-timing screen.
- **Lyrico** — Reference for external tag editor adaptation and log page interaction.
- **RawS Music** — Reference and Kotlin-port foundation for the 10-band EQ, BiQuad parametric EQ, 360-degree surround / panoramic audio, loudness processing, dynamic EQ/de-essing, Moog ladder filtering, and peak protection.
- **Light Cone Music** — Interface design and feature implementation reference.
- Thanks to Miuix, Media3, FFmpeg, Lyricon, SuperLyricApi, LyricGetter-API, lyrico-audiotag / Lyrico, TagLib, Coil, OkHttp, Reorderable, LySy, Beautiful Lyrics, RawS Music, and other open source projects used by Halcyon.

---

## 👀 Visitor Count

<p align="center">
  <img src="https://count.getloli.com/get/@kifranei_halcyon?theme=capoo-2" alt="Visitor Count" />
</p>

---

## Community Recommendations

- [Lyrico](https://github.com/Replica0110/Lyrico)
  A powerful Miuix-based music tag editor with lyric and cover matching, ReplayGain, and more.

- [RawS Music](https://github.com/QFDY-GZC/RawS-Music)
  An open-source Miuix-based local player with USB DAC exclusive mode, EQ, surround effects, and more.

- [Lyricon](https://github.com/tomakino/Lyricon)
  An Android status-bar lyric plugin with word-by-word and duet display. Xposed or LSPosed is required.

- [Prism Music](https://github.com/Ryderwe/PrismMusic-Release)
  A local music player by leguan with a beautifully designed playback experience.

- [LunaBeat](https://github.com/2755337087/LunaBeat)
  A mobile lyric timing editor and music player with polished player and lyric pages. Halcyon references aspects of its lyric timing interface design.

The update page's top-right menu offers Stable and Prerelease channels; Prerelease also receives later stable releases.

Before reporting an issue, make sure you're on the latest version and can reproduce it on a clean install (app data cleared). Upgrading without clearing data can leave stale settings that cause problems you wouldn't normally hit.
