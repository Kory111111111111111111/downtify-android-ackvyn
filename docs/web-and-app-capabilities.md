# Downtify Web & Android Capabilities Guide

Reference snapshot of the live Downtify web app (**Downtify 3.16.1**, `api_version: 1`, observed at `https://downtify.app.ackvyn.org/`), how it works, every feature available on the site, what the **Downtify (Ackvyn)** Android app already does (including Android-exclusive features), and what server-backed features can still be brought into the Android app.

---

## 1. How the Downtify Server & Web App Work

Downtify is a self-hosted music server with a single-page web UI and a mobile/client REST API:

- **Server identity & discovery (`GET /api/server/info`):** Exposes `server_id`, `name`, `product` (`Downtify`), `version` (`3.16.1`), `api_version` (`1`), `require_sign_in`, `library_only`, and a `capabilities` object (`transcoding`, `signed_urls`, `pairing`, `password_sign_in`, `podcasts`, `discover`, `lyrics`, `library_sync`, `playlist_editing`, `playlist_delete`).
- **Authentication tiers:**
  - **Web session (`downtify_session` HttpOnly cookie):** Used by the browser UI (and captured by Android for `USER`-tier routes like Monitor writes and Podcast subscriptions via `POST /api/auth/login`).
  - **Paired `CLIENT` token (`Bearer`):** Obtained by scanning a QR code / pairing code (`POST /api/auth/pair`) or signing in with username + password (`POST /api/auth/token`). Used for library sync, playback, signed Cast URLs, lyrics, loudness, Discover, Charts, and Mixes.
  - **Roles (`user` vs `admin`):** Regular `user` accounts can browse, play, download, manage their own playlists/likes/podcasts/ListenBrainz, and view stats/monitor; server-wide admin controls (music trash management, global queue pause) are restricted to `admin`.
- **On-the-fly transcoding & signed URLs:** Supports `aac`, `mp3`, and `opus` at `96`–`320 kbps` (`transcoding`), plus time-limited signed stream/cover URLs (`POST /api/v1/sign`) for Cast devices and external receivers.
- **Cross-device playback sessions (`GET /api/playback/sync`, `GET /api/playback/sessions`):** Tracks active players by device UUID (`Chrome on Windows`, `Downtify Desktop`, `Pixel 11 Pro XL`, etc.) with per-device volume and automatic sync toggles.

---

## 2. Features Available on the Downtify Website (`3.16.1`)

### Global Shell & Controls
- **Collapsible, resizable sidebar:** `Home`, `Search`, `Library`, `Queue`, `Discover`, `Stats`, `Monitor`, `Podcasts`, `Charts`, `Similar`, plus pinned playlists (`Liked songs` and custom playlists), `Settings`, `Sign out`, and version footer.
- **Top bar:** Browser history Back/Forward, global search (`Ctrl+K`) accepting text or Spotify / YouTube Music links, Keyboard Shortcuts modal (`?`, 16 shortcuts), Light/Dark quick toggle, and **Devices** popover (active sessions, per-device volume, device name, `Sync automatically`).

### Feature Pages
| Section | Routes | What It Does on the Web |
| --- | --- | --- |
| **Home** | `/` | Quick download/search bar (Spotify, YouTube Music, Deezer, SoundCloud), **Import a CSV** (Soundiiz, Exportify, etc.), **Your library** stats (tracks, albums, artists, disk size), Favorite playlists, Recently added albums, Your playlists. |
| **Search** | `/search`, `/search/<query>` | Searches YouTube Music or resolves pasted Spotify/YouTube Music URLs. Category pills (`All`, `Songs`, `Albums`, `Artists`, `Music videos`), `In library` badges, `Download`, `Watch` / `Download song + video`, `Support the artist`, `Find similar tracks`. |
| **Library** | `/library/{albums,artists,playlists,tracks,videos}` | **Albums & Artists:** filter, sort, Grid/List toggle. **Playlists:** `Import folder playlists`, `New playlist`, `Public playlists` toggle. **Tracks:** `All formats` / `MP3` / `FLAC` filter, 12 sort modes, multi-select bulk bar (`Play`, `Add to queue`, `Add to playlist`, `Download as ZIP`, `Delete from library`), per-track `More` menu (`Edit metadata`, `Play next`, `Add to playlist`, `Go to album/artist`, `Find similar`, `Where it came from`, `Save to this device`). **Videos:** saved music videos. |
| **Detail Views** | `/library/{artist,album,playlist}` | **Artist:** 6 tabs (`Albums`, `Tracks`, `Top Songs`, `Fans also like`, `Links`, `Bio`), `Edit artist`, `Find more`, `Watch artist`. **Album:** year, formats, size, `Edit metadata`, `More by <artist>`. **Playlist:** `Rename`, `Share…`, `Detach from source`, `Download as ZIP`, in-playlist search (`Ctrl+F`), 13 sort options. |
| **Queue** | `/queue`, `/queue/missing` | Server download queue (`In progress`, `Waiting`, `Done`, `Failed`, `Still missing`, `All`), `Clear done`, `Clear queue`, `Save to this device`, CSV import, and **Still missing** (persistent failed-track history with failure counts, timestamps, `Try again` / `Try all again`). |
| **Discover** | `/discover`, `/discover/finder/browse` | `Artists for you` (Deezer similar artists with `"Because you like …"` reasons), `Albums for you`, `More from your artists`, `Playlists for you` (Deezer `100%` / Spotify `This Is`), `Hidden artists (<N>)` blocklist, and **Finder Browse** (3-column artist bio, popular tracks, fans also like, full discography). |
| **Stats** | `/stats`, `/stats/year/<YYYY>` | `7 / 30 / 90 / 365 days / All time` selector, **Year in Music** shareable recaps, KPIs (`Plays`, `Listening time`, `Songs`, `Artists`, `Downloaded`, `Disk space`), `Over time` bar chart, `Top artists/songs/albums`, `Genres`, `Your downloads` disk breakdown, `Clear statistics`. |
| **Monitor** | `/monitor`, `/monitor/wanted` | `Check all now`. **Playlists tab:** watch Spotify/Deezer/YTM playlists (11 intervals from 15 min to monthly), aggregate progress + storage stats, filter/status pills, pause/resume. **Artists tab:** watch artists (`Albums`, `Singles`, `EPs`, `New releases only`) + `Based on your listening` & `Based on your library` suggestions. **Wanted tab:** tracked missing items. |
| **Podcasts** | `/podcasts` | Subscribe via RSS feed URL, Spotify show/episode link, or show name search (`Find`), with automatic download of new episodes. |
| **Charts** | `/charts/{tracks,albums,artists,playlists}` | Deezer global charts (top 25 per category), multi-select tracks, `Play`, `Find similar tracks`, `Download`, links into library or search. |
| **Similar** | `/similar` | `Artist` + `Track` radio recommendations from YouTube Music; play in full or download. |
| **Settings** | `/settings/{general,apps,about}` | **General:** account, storage, username/password change, theme (`Dark`/`Grey`/`Light`/`System`), 14 languages, `Show lyrics in the player`, `Play music videos`, `Normalize playback volume`, `Show public playlists`, `Show albums in search`. **Apps:** Android/iOS pairing, **Subsonic/OpenSubsonic** (`/rest` + app passwords), **ListenBrainz** (scrobbling, Navidrome dedup, Weekly playlists auto-watch), **Paired apps** list + `Unpair`, `Sign out everywhere`. **About:** version, changelog, docs/source links. |

---

## 3. What the Android App (`Downtify (Ackvyn)`) Already Does

### Parity with Web
- **Core:** Discovery/QR/password pairing, incremental library sync, Home (Jump back in, Favorite playlists, Recently added), Search (songs, albums, URL resolve, batch download), Library (Albums, Artists, Playlists, Tracks, Liked songs, custom tab order), Artist/Album/Playlist detail views.
- **Discovery & Extras:** Discover (artists, albums, playlists), Charts (Tracks, Albums, Artists, Playlists with sorting), Similar tracks, Podcasts (browse top charts + search + RSS/Spotify resolve + subscribe + episode playback/download), Monitor (Playlist watches with progress ring, pause/resume, check now, delete), Stats (KPIs, top artists/songs/albums), Music Trash (admin pairing).
- **Playback:** Wi-Fi / Mobile data quality + transcoding, synced lyrics, loudness normalization, queue management (Play next, Add to queue, drag reorder).

### Android-Exclusive Features (Not on the Website)
- **Generated Mixes (`Side menu → Mixes`):** Builds mixes from liked songs, your library, or a named song, lets you review/prune tracks, and runs a durable Room + WorkManager **Save and fetch** pipeline that reuses existing library tracks, downloads missing ones, and creates a manual playlist on the server.
- **Offline Downloads & SAF Storage:** Download tracks/playlists/albums to app storage or a user-chosen SD/SAF folder, Android 16+ Live Update progress notifications, strong HTTP validator resume, smart skip + one-tap Retry.
- **Google Cast & GMS-Free Native CastV2:** Rolling windowed queue (`CastQueueWindow`), signed URLs + cover art, shuffle/unshuffle/reshuffle while casting, full logical queue restoration on disconnect, and a pure-Kotlin CastV2 engine for de-Googled phones.
- **Material 3 Expressive Home Screen Widgets:** Size-responsive Compact, Expanded, and Cover Art widgets with dynamic album-art theming and wavy/flat progress bar.
- **Android Auto:** Browseable media library and playback resumption in the car.
- **Customization & Updater:** Dedicated Customize screen, 5 selectable M3E adaptive app icons, spinning jukebox Vinyl mode with progressive play-count wear, swipe gestures, and a signed-APK GitHub Releases in-app updater.

---

## 4. What We Can Still Build in Android (Opportunities from the Server)

Even if something isn't exposed in Android's UI yet, the server already has working endpoints for it. Grouped by practicality:

### High-Value / Ready on the Server Today
1. **Server Download Queue & "Still Missing" Screen (`GET /api/queue`, `/api/queue/state`, `/api/queue/missing`):**
   - Android already calls `GET /api/queue` internally for Mixes, but has no screen showing what the server is currently downloading, what failed, or why (e.g. >15 min skipped tracks), nor a `Try again` button.
2. **Manual Playlist Management (`POST /api/v1/playlists`, `POST /api/v1/playlists/tracks`, rename/delete):**
   - Android already uses `createPlaylist` and `editPlaylistTracks` under the hood for **Mixes**, but users can't yet create an empty playlist, add/remove individual songs from a track's `More` menu, or rename/delete a playlist from Library.
3. **Monitor: Artists & Wanted Tabs (`/api/monitor/artists`, `/api/monitor/artist-suggestions`, `/api/monitor/wanted`):**
   - Android's Monitor screen currently only shows **Playlists**. Adding **Artists** (watch for new Albums/Singles/EPs + personalized suggestions) and **Wanted** brings full parity with the web Monitor page.
4. **Discover: Finder Browse, "More from your artists" & Blocked Artists Manager:**
   - Surface `/api/finder/artist` + `/api/finder/artist/albums` (artist bio, popular tracks, fans also like, full discography with `Download`), `More from your artists` on Discover, and a **Hidden artists** list (`GET /api/discover/blocked` + unblock) in Discover/Settings.
5. **Deeper Stats (`GET /api/stats`):**
   - The web `/api/stats` payload already returns `Over time` daily plays/downloads, `Genres` breakdown, and `Your downloads` disk space by artist—Android currently renders the KPIs and top lists, so charting the rest needs no server changes.

### Medium-Term / Requires Web-Session (`USER` Tier) or Server Support
6. **Paired Devices & Session Management (`GET /api/auth/devices`, `Sign out everywhere`):**
   - Let users inspect all paired phones/browsers (`last_seen`, IP, platform) and unpair old devices directly from Android Settings.
7. **ListenBrainz & Subsonic App Passwords (`GET /api/me/listenbrainz`, `GET /api/auth/subsonic`):**
   - Configure ListenBrainz scrobbling and `Weekly Exploration` / `Weekly Jams` auto-watches, or generate Subsonic `/rest` app passwords from mobile.
8. **CSV Playlist Import & Music Video Search (`/api/music-video/search`):**
   - Pick a `.csv` from Soundiiz/Exportify via Android's file picker to batch-import playlists, or play/save music videos from Search.
9. **Metadata Editing (`Edit metadata` on tracks/albums/artists):**
   - Useful for fixing mismatched tags or cover art without opening a desktop browser.
10. **SSO / OIDC Sign-In (Blocked on Server):**
    - Currently hidden in Android because the server's OIDC callback redirects back to the web app rather than returning a mobile pairing token/deep link. Can be re-enabled once the server supports a mobile OIDC callback.

---

## 5. Observed Server API Reference (`Downtify 3.16.1`)

- **Auth, Identity & Pairing:** `GET /api/version`, `GET /api/server/info`, `GET /api/check_update`, `GET /api/auth/status`, `POST /api/auth/pair`, `POST /api/auth/token`, `POST /api/auth/login`, `GET /api/auth/devices`, `GET /api/auth/subsonic`, `GET /api/me`, `GET /api/me/storage`, `GET /api/me/listenbrainz`, `GET /api/me/listenbrainz/discovery`
- **Library & Playback:** `GET /api/v1/library`, `POST /api/v1/sign`, `GET /api/v1/tracks/{id}/lyrics`, `GET /api/v1/tracks/{id}/loudness`, `GET /api/v1/likes`, `PUT /api/v1/likes`, `GET /api/v1/playlists`, `PUT /api/v1/playlists/favorite`, `POST /api/v1/playlists`, `POST /api/v1/playlists/tracks`, `POST /api/library/lookup`, `GET /api/library/summary`, `GET /api/library/albums`, `GET /api/library/saved-links`, `GET /api/v1/library/trash/capabilities`, `GET /api/playback/sync`, `GET /api/playback/sessions`, `POST /api/activity/playback`, `GET /cover`, `GET /downloads/{path}`
- **Search, Finder & Media:** `GET /api/songs/search`, `GET /api/albums/search`, `GET /api/artists/search`, `GET /api/music-video/search`, `GET /api/url/resolve`, `GET /api/similar/tracks`, `POST /api/stream/prefetch`, `GET /api/finder/artist`, `GET /api/finder/artist/albums`, `GET /api/finder/albums/track_counts`
- **Queue & Monitor:** `POST /api/download/batch`, `GET /api/queue`, `GET /api/queue/state`, `GET /api/queue/missing`, `GET /api/monitor/playlists`, `GET /api/monitor/progress`, `GET /api/monitor/stats`, `GET /api/monitor/artist-suggestions`, `GET /api/monitor/wanted`
- **Discover, Charts, Podcasts & Stats:** `POST /api/discover`, `POST /api/discover/collections`, `GET /api/discover/blocked`, `POST /api/discover/blocked`, `DELETE /api/discover/blocked`, `GET /api/discover/chart`, `POST /api/discover/listens`, `GET /api/podcasts/shows`, `GET /api/podcasts/search`, `POST /api/podcasts/resolve`, `POST /api/podcasts/subscribe`, `GET /api/stats`
