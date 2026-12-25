# For whoever changes this project, person or AI

Zinema is a home film site (`server.mjs`, `lib/`, `public/`) and an Android app (`android/`) for local h5ai media servers. The app shows the same pages as the site: `public/` is packed into the APK, and `window.Native` in `public/app.js` tells the two apart.

## Publishing an update

Change the code, then run one command. It takes the next version number, builds, signs, commits, pushes and makes the GitHub release that phones look at:

    powershell -ExecutionPolicy Bypass -File tools\publish.ps1 -Notes "What is new" -Yes

Add `-DryRun` first to try everything without uploading. People double-click `PUBLISH.bat` instead. It needs `gh auth login` once on each PC, and gets Java and the Android SDK by itself.

First write what changed under a new `## <version>` at the top of `CHANGELOG.md`, in plain words for the people who use the app; the script puts that text on the release page. Keep the list of features in `README.md` true.

Publish only when the owner asked for it. Do not make releases by hand: phones need `version.json`, which the script writes.

## Rules

- `android/porda.jks` and `android/keystore.properties` are the signing key. Never commit, print, upload or replace them. With another key phones refuse the update.
- `android/tmdb.txt` holds the owner's TMDB key, which is built into the APK. Never commit, print or upload the file. Without it the app is built without ratings.
- Keep the application id `app.porda`, the preference names and the `porda.` storage keys. They are old names, but changing them loses people's history and downloads. The name people see is Zinema, never the old one.
- Do not edit `android/version.properties` or `android/repo.txt`; the script does.
- `android/app/src/main/assets/library/` is a starting list of titles and stays out of git. Without it the app still works, but its first start takes longer.
- `android/app/src/main/assets/intro.m4a` is the tune of the opening. Its licence allows it in the app, not as a file to pass on, so it stays out of git. Without it the opening is silent.
- The owner wants plain screens: few colours, short words, no explaining of what is obvious.
- The Android app, the website and the Windows app show the same pages from `public/`. On the phone `window.Native` answers them, elsewhere `public/web.js` does. A new method of `Native` needs an answer in both, or its row goes into `PHONE` in `web.js`.
- `windows/` is the Windows app: Electron starts `server.mjs` for this PC only and shows it. To build it: `npm install` in `windows`, `node node_modules/electron/install.js`, and `ffmpeg.exe`, `ffprobe.exe`, `LICENSE` from the essentials build of gyan.dev in `windows/bin`. `tools/publish.ps1` then builds and uploads it too.
- `public/glass.css` is the look on top of `style.css`. `lens.js` bends the light, `touch.js` moves the drop of glass and the big posters. `choices.js` draws the list of every `<select>` on a PC. Watch out for a MutationObserver that sees its own changes. Blur belongs on things that stay in place (bars, sheets), never on what scrolls. `everywhere()` in `lens.js` marks every floating thing on the screen as `.pane`; `glass.css` makes panes clear, or blurred with `.frost` (on weak devices `.frost.weak`, where only bars and sheets are really blurred). Chosen buttons (`.on`, `.ticked`, `.main`) stay solid, because their text is dark.
- In the Windows app maximized means full screen (`full()` in `windows/main.mjs`); the page draws the buttons of the window (`#ribbon`). A film never makes a small window bigger by itself. `kept` in `player.js` holds what must survive a change of episode.
- iPhones cannot use MediaSource: `lib/hls.mjs` gives them the film as a list of short files (`/hls/...`), converted as they are asked for. `player.js` chooses with `HLS`.
- `history.state.d` counts the steps from Home. Open a section of the bar with `section()`, anything else with `nav()`, or Back goes wrong. Android asks `window.zback()`.
- `android/app/src/main/assets/genres.tsv` comes from `node tools/genres.mjs` (needs `android/tmdb.txt`; it goes on where it stopped). It stays out of git. Without it the app learns forty titles at each look at the servers.
- Long lists are made of `.block` grids of twelve cards with `content-visibility`, so only what is near the screen costs time. The column counts in `style.css` must divide twelve.
- Other servers (Emby, Jellyfin): `Servers.kt` and `Emby.kt` on the phone, `lib/servers.mjs` and `lib/embylib.mjs` for the website and Windows. The pass of a server never goes to the pages or into a log; the website hands such files on through `/via/`. Do not put addresses of other people's servers into the app: users add their own. `*EmbyTest*` and `EMBY_TEST=host:port` need a real server and are skipped without one.
- The media servers answer with an empty page when a request has no User-Agent.
- The owner wants the app light, smooth and simple, with a blue seek bar in the player and a blue light in the bottom bar.

## Where things are

| | |
|---|---|
| Pages, themes, settings screens | `public/app.js`, `public/style.css` |
| Website's own player | `public/player.js` |
| App's player (libVLC) | `PlayerActivity.kt`, `SoundService.kt` |
| Reading the servers, search, home rows | `Library.kt`, `Parse.kt` (the site has the same rules in `lib/`) |
| Downloads | `Downloads.kt`, `Parts.kt`, `Places.kt` |
| Updates | `Updates.kt` |
| Profiles, kids mode, PIN | `Profiles.kt`, `Settings.kt`, `Store.kt` |
| App lock, backup | `Gate.kt`, `Backup.kt` |
| New episodes | `Episodes.kt` |
| Rating, story, cast | `About.kt` |
| Opening animation | `Intro.kt` |

Kotlin files are in `android/app/src/main/java/app/porda/`. Change a naming rule in both `Parse.kt` and `lib/parse.mjs`, and raise the `v3` in `lib/library.mjs`. `LookTest` draws the player and the opening to `android/app/build/look-*.png`.

Checks: `node --check public/app.js`, and in `android/`: `gradlew.bat :app:testDebugUnitTest --tests *IntroTest* --tests *DeleteTest* --tests *FeatureTest*`, which the publish script also runs. `*PartsTest*`, `*LibraryTest*` and `*MemoryTest*` need the media servers.

Inside Kotlin's `apply { }` a short name such as `end()` or `text` belongs to the object in the block, not to the class around it. That once closed the app at every start.
