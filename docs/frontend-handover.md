# Camera UI implementation

Screenshots use synthetic files, not live camera data.

![Menu](screenshots/menu.png)
![Photos](screenshots/gallery.png)
![Settings](screenshots/settings.png)

## Interface and navigation

The local ES5 interface lives in `app/src/main/assets/ui/`. `MainActivity` hosts
it in a landscape WebView, forwarding Sony and Android D-pad keys. The layout
fills the actual viewport width and height, including 640×480 camera screens.
Only essential titles, counts, filenames, progress and actions remain.

Center/OK activates controls or toggles a photo. Gallery pages contain up to 18
lightweight tiles; no full-resolution images are decoded. Select Photos hides
uploaded files by default. Build 27 shows photos in reverse library order,
consistently across pages and both filters. Photo IDs remain stable for selection
and thumbnail requests. The gallery cursor stays on the photos and runs on across
rows and pages (`STGNavigation.photo`). Wheel: photo by photo; top dial: page,
wrapping at the ends; PLAY: next day; Fn: tick the day; C2: tick all new or clear;
AEL: New/All; C1: upload the ticked photos.
Menu returns or requests a stop. Native login, Wi-Fi and advanced settings remain.
Local URL callbacks avoid pre-17 JavaScript interface reflection exposure.

Build 26 makes the orange Home fill follow the white cursor border and draws
gallery checkmarks using CSS borders instead of a font glyph. Upload progress
loads a small preview for the current photo, reusing the gallery cache when
available and requesting only one image otherwise. Changes of photo clear the
previous preview and reject stale replies; repeated progress updates reuse it.
Missing previews retain the filename card. See the updated
[Home cursor](screenshots/menu-focus.png),
[selected-photo markers](screenshots/cursor-selected.png), and
[upload preview](screenshots/uploading.png). These use synthetic photo data.

Build 24 gives the Choose Photos footer fixed slots for Back, Fn/New, centered
page arrows/count and the filename (replaced in build 46). Controls reserve their focus-border space,
so focus and font fallback cannot shift the right-hand content off-screen.
Long filenames are ellipsized within their own slot. Browser checks verify
component bounds, non-overlap, label visibility and `167 / 167`, including a
monospace fallback font; hardware verification remains pending.

Thumbnails load for the visible page, then for the page that follows in the direction last turned. `Thumbnails` reads the first 64 KB of a
JPEG or RAW file and passes on the 160×120 JPEG that Sony stores there, without
decoding or caching it on the camera. One message carries the whole page; the UI
keeps the last 108. Ticking a photo changes only its tile. `Thumbnails:` logs
contain counts, `readMs` for the card and `shownMs` until the last picture is
decoded. A page of 18 took 6.9 s on build 35 (`ExifInterface`, re-encoding and a
file cache) and 3.4 s on build 37, sent by rows. Two photos took 41 ms there, so
painting is the likely cost: build 38 repaints once and has no tile gradients.

Upload progress now separates sent files from saved files. `transferred` advances
as soon as an upload token is received; `completed` still advances only after
Google confirms media creation. Orange solid segments and the main percentage
include transferred files instead of waiting for ten-file confirmation batches.
The count says “sent”; the status separately says how many are saved. Up to 30
segments represent the whole batch, grouping photos in larger batches. Floats,
opaque fills and visible borders avoid legacy inline-block rendering problems.
The connecting arrow is drawn with CSS borders/shapes, replacing a font glyph.

Build 23 replaces the Home/gallery shadow-based cursor with a real 3px white
border, using the same rendering mechanism that worked in Settings on the camera.
The focus rule overrides primary actions, selected photos and footer controls.
Focused selected photos retain their orange checkmarks; their orange borders
return when the cursor moves away. Browser checks also run with shadows disabled.
The updated border still needs hardware verification.
See the [selected-photo cursor preview](screenshots/cursor-selected.png).

Build 22 addresses the camera report of compressed, upward-shifted screens and
Home navigation failures. The native WebView supplies its measured width/height,
divided by its page scale, on page completion and size changes. JavaScript retains
those dimensions across load/resize callbacks instead of reusing document metrics.
The main container is explicitly block-level, and focus no longer calls
`scrollIntoView` on the fixed canvas. Both dials move/wrap between controls on
Home, Settings and result screens.
ADB confirmed build 21 had a full 640×480 native window. Its screenshot service
was unavailable, so the precise legacy rendering cause and build 22's hardware
result remain unverified.

Build 21 follows a PDF design reference. It uses the centered three-action home layout, six-column photo
grid, translucent panels, orange selections, separate upload/action areas,
segmented progress, completion/error screens, and five settings rows.
Sora and Figtree are bundled as static TrueType fonts with OFL licenses. Text is
larger than the PDF, especially on the 640×480 camera. The background glow is one
static bitmap; older WebView-safe floats and absolute positioning avoid live blur.

The UI exposes supported operations: Sync Today, RAW inclusion, Wi-Fi keep-alive,
account sign-in, network settings, and advanced settings. Fn ticks a day,
C1 uploads, AEL filters, and Menu returns/stops/exits. Labels reflect those
camera mappings. Stop replaces the PDF's pause control. Automatic start,
automatic power-off, and device-code sign-in from the reference are not implemented;
sign-in uses a phone, see **Sign-in**. Photos
fall back to gradient file cards when an embedded preview is unavailable,
with filenames and a focused-filename label.

## Sync Today

The reference day is the newest capture datetime in Sony's photo database,
including already uploaded photos. It never uses the camera current-time API or
filesystem modification dates. JPEG EXIF capture dates provide a fallback when
the database is unavailable. Only unuploaded files matching that day are synced;
unknown-date files remain available for manual selection.

## Large-card indexing

Nothing is read until the user starts a scan from Home. `ScanTask` runs it on one
background worker and `ScanControl` ends it at the next folder, database row or
photo when the user presses MENU, opens another screen or leaves the app.

- `FilesystemScanner` lists `DCIM` names only; no per-file type, size or date
  calls. Clip folders are searched only when videos are enabled. Photos outside
  `DCIM` are no longer included.
- `PhotoDates` reads Sony's database newest recording first and stops after 20
  rows that match the index, or 100 when at most 50 photos remain unknown. A
  formatted, reused card shows different dates there and is read in full.
- `PhotoDateIndex` stores dates in `PRIVATE/STG/DATES.IDX`, written only when
  changed. JPEG and RAW of one shot share an entry. Photos without any date are
  remembered; read failures are retried.
- "Today" is the latest capture day among photos still on the card, RAWs included.
- RAW visibility, upload history and delete-after-upload update the last scan in
  memory. Changing the video setting requires a new scan.

The bridge sends photos packed as `names` (joined by `/`) and `flags` (one digit
each: 1 uploaded, 2 latest day). `STG.device` carries battery, storage and Wi-Fi,
so Home works before a scan. Edits to a photo's own date with the same number and
no new database row need `DATES.IDX` deleted.

## Uploads and connectivity

Google Photos remains the destination. File bytes stream in bounded buffers to
EOF; a successful media creation response with a media ID is required before
recording success or deleting a file. Errors show the stage and safe HTTP,
authentication, network or TLS details without revealing tokens. Cached tokens
refresh when needed. Settings → Google account shows the sign-in, changes the
account or signs out; upload history remains intact.

### Sign-in

`SignInActivity` shows a QR link to `web/photos-login`, a static page published at
`SignInRequest.PAGE`. The page sends the phone to Google and shows the returned
code as a second QR, `PHOTOS1:<state>:<code>`. The camera photographs it and
`AuthenticationManager.exchange` trades it for a refresh token in `C.DAT`. PKCE
ties the code to this camera; a code for another request is refused. The photo
of the phone is recorded as uploaded, so it is not backed up. Home offers sign-in
when none is saved. An upload that needs one opens it and then continues. Tokens
from the original author's client no longer work.

Keep Alive holds permitted Wi-Fi and CPU locks while the app is in the foreground, checks the connection
every 30 seconds, and reconnects saved networks when disconnected. Uploads refresh
the connection before starting and wait briefly for recovery. Radio enable and
reconnect commands pause during sign-in and photo requests, resuming afterward;
a failed request must return before reconnecting. Permission failures are logged
once per activity. Sony auto-power-off broadcasts are sent only when the required
power state changes. Build 26 stops renewal and releases locks on pause even if an
upload request is still finishing. Background upload cancellation still takes
effect between requests. Returning starts renewal according to the setting/upload
state. `Wi-Fi keep-alive: started/stopped` logs allow camera verification.
Exiting leaves the radio enabled.

The revised build 27 adds **Reconnect & retry** to recoverable upload failures,
focused by default so OK starts recovery. It reconnects the saved Wi-Fi network
and continues the retained batch, preserving counts and skipping saved files.
Queued tokens that have never been submitted for media creation are saved first.
Resumable transfers query and continue at Google's accepted offset; raw uploads
restart the interrupted file. Retry state remains in memory while this activity
lives. Changing files or a terminated/expired session starts a new byte upload.
An uncertain media-creation response keeps Choose network/Back and asks the user
to check Google Photos before retrying, preventing duplicate creation.
See the [recoverable failed screen](screenshots/error.png).

Photos that fit the memory budget use Google's raw upload protocol, saving a
session-start request. A direct network failure falls back to resumable upload;
media creation still happens only after a valid token. Larger photos use bounded,
ordinary buffered resumable POST requests. Neither explicit URLConnection streaming
API is used. Blocks start at up to 6 MiB, bounded by one quarter of available Java
heap; slow requests and recoveries shrink them. HTTPS keep-alive is allowed and drained responses return connections
to the native pool. Actual reuse depends on the camera and server.

The interface reports accepted-byte progress and throughput. Logs also include
actual memory budgets and total file time through media confirmation. After a batch, upload
history updates locally; the card is not scanned again. On a network failure
or HTTP 5xx, at most two recoveries per file reconnect between requests, query the
server's accepted offset and seek to that offset. Sessions can survive a failed
attempt for manual retry within this running app, not across app restarts. Media creation is never automatically
retried after an uncertain result, avoiding duplicate photos. Stop takes effect
between blocks; an in-flight request can delay it. Requests use 15-second connect
and 45-second read timeouts. The old native streaming paths are excluded because
both chunked and fixed-length modes reset the tested camera during photo writes.

Since build 39 photo bytes first go through `PhotoStream`, a fast path on the
camera's own TLS socket: live progress every second, and Stop also interrupts a
request in flight. The paths above are its fallback. It turns itself off if the
camera restarts during an upload.

Sign-in uses the existing compatible Android HTTP transport; uploads use the
camera’s default HTTPS transport with normal certificate validation. No generic
SSL-provider preflight blocks requests. Actual TLS handshake failures are reported
without claiming that a relay is required.

## Temporary HTTPS and upload diagnostics

Settings → More → Check HTTPS issues unauthenticated GET requests to the Photos
upload and OAuth token endpoints. HTTP errors such as 401 or 405 still prove a
successful HTTPS handshake; the probe does not upload photos or sign in. Native
request latency and negotiated cipher are logged, along with Java-advertised
protocols where available. Advertised protocols never gate requests, and cipher
names alone do not establish the negotiated TLS version.

Settings now offer fresh HTTPS connections per block, a smaller 2 MB block cap, and
an experimental raw stream for large photos; all default off. The raw stream uses
the legacy manual chunked header and falls back to resumable upload after a network
failure. Old chunked/64 KB test settings are ignored. These options affect uploads
you start normally; no automatic test photos are created. Compare similar-sized new
files, changing one option at a time.

`Upload timing` logs separate connection setup, file copying and response time.
`Upload block accepted` logs block size, duration, accepted offset and throughput;
`Upload bytes complete` reports total byte-upload throughput. Media creation is
confirmed separately. No tokens, session URLs or photo filenames enter these
measurement lines. Measurements include request overhead and must be repeated
on the camera to establish a practical speed ceiling. TLS record sizes are chosen
by the provider, independently of resumable block size.

An observed ADB transfer of 10 MiB of generated zeros took 16.305 seconds
(0.613 MiB/s) on the connected camera. This is a camera-to-PC transport reference;
ADB overhead, TLS work and Google server behavior prevent treating it as an upload
speed ceiling. No photo data was used in this benchmark.

See [Google's protocol documentation](https://developers.google.com/photos/library/guides/resumable-uploads).

## Validation

```bash
source env.local.sh
bash gradlew :app:assembleDebug :app:testDebugUnitTest :app:lint -PcameraSideBySide --offline
node tests/navigation.test.js
bash tests/check-ui.sh
```

JUnit covers capture dates, cache invalidation, partial reads, resumable block
alignment and byte integrity, lost acknowledgements, cancellation, trusted session
URLs, API response validation, thumbnail parsing and safe errors. Install the local screenshot tool
with `npm install --prefix .tools/ui-browser --no-audit --no-fund playwright@1.48.2`.
Browser checks cover seven screens at 854×480, 424×240, 640×480, and 960×540,
including exact viewport sizing, loaded local fonts, control bounds, and grid bounds.
Seven additional cases emulate a 385×289 logical viewport, an unrecognized main
element, stale half-height document metrics and forbidden focus scrolling. They
check native sizing persistence and Home/Settings dial navigation. Thumbnail cases
use a deterministic JPEG fixture under a separate cache path, await actual image
decoding, page forward/back and reject stale replies. The same fixture is used for
all synthetic photos; previews do not establish camera thumbnail access. Progress
preview checks verify decoding, single-image requests, cache reuse and rejection
of replies for previous upload photos. Home checks verify the orange fill follows
the cursor. Native Wi-Fi pause/resume behavior still requires a camera test. Progress
checks cover sent-before-confirmed counts, large batches and orange segment paint.
Screenshots wait for fonts rather than relying on headless window dimensions. These tests
do not replace camera checks for keys, database access, Wi-Fi, login or uploads.

## Installing version 2.0

`-PcameraSideBySide` builds package
`io.github.nzzlinh.photos.v2`, preserving the installed official package.
The named test APK is `app/build/outputs/apk/debug/stg-uploader-2.0-camera-test.apk`.
Run `bash scripts/deploy-camera.sh <camera address>` to install it over ADB.
Both packages share `PRIVATE/STG`; avoid simultaneous uploads. Original-package
updates require the same signing key as the installed app.
