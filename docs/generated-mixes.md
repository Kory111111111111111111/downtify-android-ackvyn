# Generated mixes

## Integration plan

1. Reuse Similar's server recommendations; sample up to three liked/library songs,
   or use an explicit artist and song. Interleave the results, deduplicate source
   identities and artist/title pairs, and limit repeated artists and mix size.
2. Offer a review screen under **side menu → Mixes**, following existing Compose
   Route/Screen/ViewModel, Material components, spacing, artwork and inset patterns.
   Generating does not download music. The user chooses what to save.
3. Preflight detailed `POST /api/library/lookup` before creating a new manual
   playlist with the existing mobile API. Reuse library files and ask the existing
   batch endpoint to fetch missing songs without creating an imported playlist.
4. Persist pending saves in Room and resume them with WorkManager. Resolve server
   file paths to mobile library IDs, append each resolved song without duplicates,
   and retain failed/pending items for explicit retry. Never edit existing playlists
   on a create-name collision, or send old work to another pairing.
5. Add model, contract, persistence/recovery and screen tests, then run formatting,
   static analysis, builds and the harsh-adversarial-reviewer quality gate.

## Contract and boundaries

- Only the Android repository changes. No new server endpoints or external keys.
- Requires `capabilities.playlist_editing` and detailed library lookup. Older servers
  show an actionable compatibility message rather than falling back to title-only
  matching for writes.
- Recommendations and downloads use the user's existing server and its policies.
- The saved result is a normal manual Downtify playlist, accessible to that account
  from the web app and other clients that expose the server's playlists. The mix's
  generation recipe and pending-save bookkeeping belong to this installation.
- This is a one-time generated selection, not a Monitor watch. Regeneration creates
  another reviewed selection, and saving always asks for a new playlist name.
- Server downloads continue without the phone. Adding their completed files to the
  playlist requires Android background execution; force-stop/Doze can delay this
  until Android permits work or the app is reopened. Failed songs are not marked saved.
- If the create response is lost, a name collision is shown instead of assuming an
  existing playlist is ours. Check the web library and use another name if necessary.
- Stopping local tracking does not cancel server downloads or delete files/playlists.
- Playlist entries are appended in recommendation order among the songs available
  in each pass; later arrivals follow them. The app never reorders a saved playlist
  because doing that could overwrite edits made in the web app while a mix builds.
- Existing active download jobs are reused. A manual Retry retries only unresolved
  recommendations; its intent is consumed once, not on every WorkManager backoff.
- Background lookup, queue and write requests carry the original pairing's token
  explicitly, rather than letting the shared interceptor pick up a later account's
  credentials. Owner checks stop subsequent work after the pairing changes.

## How to use and verify

1. Pair to a server advertising `capabilities.playlist_editing`, with detailed
   library lookup support. Open **side menu → Mixes**.
2. Choose **Liked songs**, **My library**, or **A song** (enter artist and title).
   Pick an upper limit of 10, 20 or 30 songs and tap **Generate mix**. No music is
   downloaded by this step. Results may be shorter; repeated artists are capped.
3. Uncheck unwanted recommendations, enter a new playlist name, and tap
   **Save and fetch**. The saved-mix card shows progress and offers **Open playlist**.
4. Check the same account's **Library → Playlists** in the web app. Songs already
   present are reused and downloaded recommendations join as they become available.
5. Leave/reopen Android during a save. Completed items must not duplicate. If a
   song fails, **Retry** keeps completed entries. **Remove from this list** asks
   before abandoning unfinished tracking and does not delete anything on the server.
6. Try an existing name: it must show a collision, never modify that playlist.
   The reviewed selection stays available to save under a different name.
7. On an older server or in library-only mode, the screen explains why generation
   is unavailable. On a 360 × 640 phone the drawer scrolls while Settings stays fixed.

Automated coverage uses fabricated metadata and MockWebServer, not external music:
model selection/deduplication; raw payload preservation; lookup source-to-library IDs;
interrupted saves, retries and cancellation; pairing isolation; schema 5 → 6 preserving
offline choices and lyrics offsets; small-phone review/confirmation/drawer behavior.
Real-server/device playback is a separate acceptance check; do not confuse mock HTTP
coverage with an observed live deployment.

## Adversarial review and verification record

**Verdict: CONDITIONAL APPROVAL.** The implementation and automated regression
checks are complete, with no outstanding feature-specific findings in the final
review. This is not a clean whole-repository release gate: existing static-check
debt and a live server/phone acceptance run remain outside this implementation's
verified evidence.

| Suite | Passed | Failed | Existing skipped benchmarks |
| --- | ---: | ---: | ---: |
| core:model | 108 | 0 | 0 |
| core:network | 48 | 0 | 0 |
| core:data | 113 | 0 | 0 |
| core:player | 79 | 0 | 0 |
| app | 199 | 0 | 2 |
| **Total** | **547** | **0** | **2** |

The two skipped tests are the existing `DerivedLibraryStateTest` benchmarks. No
tests were disabled by this change. The original drawer tests are retained; the
new small-phone scrolling check is in a separate `MixesDrawerTest`.

The test/build tasks exercised were:

```text
:core:model:test :core:network:testDebugUnitTest :core:data:testDebugUnitTest
:core:player:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug
```

On this Windows machine, Robolectric's native SQLite exceeds MAX_PATH with the
host's long temporary directory and descriptive test names. The passing run used
a temporary Gradle init script setting Test JVM `java.io.tmpdir` to a short local
directory. No repository test configuration or assertions were weakened.

Review fixes, backed by regression checks and source inspection:

- Interleave and deduplicate recommendations; cap request fan-out and artist repeats.
- Preflight lookup support before creating a playlist; never claim an existing
  playlist after a name conflict or a lost create response.
- Preserve opaque song objects; use exact server-resolved file paths and mobile
  IDs for writes instead of best-effort artist/title matching.
- Recover from lost append responses without duplicate tracks; reuse running
  downloads; expose failed downloads and retain successful additions.
- Consume explicit retry intent once per WorkManager request, and chain a retry
  after a worker that has just emitted its failure.
- Bind requests to the original pairing's authorization header, reject an owner
  change before/after calls, and preserve normal 401 revocation handling.
- Keep save checkpoints durable through schema migration and app restart; propagate
  coroutine cancellation and do not resurrect a locally dismissed save.
- Require a successful library refresh before claiming additions are ready in the
  Android UI, and defer opening a playlist that has no available tracks yet.
- Reuse Material/design-system rows, typography, spacing, insets and previews;
  translate all labels and count plurals into all eight supported languages.
- Keep Settings visible in the scrolling drawer and confirm removal of unfinished
  tracking. Do not reorder a playlist over concurrent web edits.

Scoped Spotless formatting passes for the changed Kotlin files. Whole-repository
Detekt still reports 57 findings in existing code; no new mix implementation/test
file appears in those findings. Whole-repository Spotless also reports existing
formatting violations outside this feature. Android lint was run, not disabled;
its existing errors include playback permission visibility, Media3 opt-in usage,
vector tint attributes and untranslated widget strings. The mix's three count-label
warnings found during review were fixed with plural resources.

No real music was fetched in verification. No server repository, installed app,
version number, signing configuration or GitHub release was changed.

## Sources

- [Mobile playlist writes](https://downtify.henriquesebastiao.com/api-reference/#mobile-playlist-writes)
- [Detailed library lookup](https://downtify.henriquesebastiao.com/api-reference/#post-apilibrarylookup)
- [Batch download](https://downtify.henriquesebastiao.com/api-reference/#post-apidownloadbatch)
- [WorkManager constraints and retries](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)
