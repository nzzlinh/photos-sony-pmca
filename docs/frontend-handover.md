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

Center/OK activates controls or toggles a photo. Gallery pages contain up to 12
lightweight tiles; no full-resolution images are decoded. Fn selects new files,
C1 toggles the new-only filter, and footer controls paginate or upload selections.
Menu returns or requests a stop. Native login, Wi-Fi and advanced settings remain.
Local URL callbacks avoid pre-17 JavaScript interface reflection exposure.

## Sync Today

The reference day is the newest capture datetime in Sony's photo database,
including already uploaded photos. It never uses the camera current-time API or
filesystem modification dates. JPEG EXIF capture dates provide a fallback when
the database is unavailable. Only unuploaded files matching that day are synced;
unknown-date files remain available for manual selection.

## Large-card indexing

The card is traversed once for JPEGs, RAWs and enabled videos. RAW capture dates
still contribute to the reference day when RAW uploads are disabled. Sony local
capture-date and DCF columns are read in one query when supported; unsupported
columns or values fall back to the original metadata decoder.

A disposable `photo-dates.idx` cache in the app's private files directory stores
capture dates keyed by absolute path, size and modification time. Those filesystem
values validate the cache; they never determine Sync Today. An unchanged card
skips metadata and EXIF decoding. New or changed files are indexed again; removed
entries are pruned when the index is rewritten. Missing dates and corrupt caches
are retried safely. The first scan on a provider without bulk columns can still
be slow. Edits preserving both file size and modification time require clearing
this cache. Upload history in `PRIVATE/STG/DB.TXT` is independent.

`LOG.TXT` records listing/date durations and cached, direct, decoded and EXIF
counts to measure performance on the camera without logging photo names.

## Uploads and connectivity

Google Photos remains the destination. File bytes stream in bounded buffers to
EOF; a successful media creation response with a media ID is required before
recording success or deleting a file. Errors show the stage and safe HTTP,
authentication, network or TLS details without revealing tokens. Cached tokens
refresh when needed. Settings → Sign-in offers a confirmed reset of saved login;
upload history remains intact.

Keep Alive holds Wi-Fi and CPU locks while active, checks the connection every
30 seconds, and reconnects saved networks when disconnected. Uploads also refresh
the connection immediately and wait briefly for recovery. Healthy Wi-Fi is never
cycled. Locks release when inactive; exiting does not disable the radio.

Requests use 15-second connect and 45-second read timeouts. Cancellation is
cooperative; an in-flight request can delay stopping. Automatic retry after an
uncertain media creation is intentionally avoided to prevent duplicate uploads.
Sign-in uses the existing compatible Android HTTP transport; uploads use the
camera’s default HTTPS transport with normal certificate validation. No generic
SSL-provider preflight blocks requests. Actual TLS handshake failures are reported
without claiming that a relay is required.

## Validation

```bash
source env.local.sh
bash gradlew :app:assembleDebug :app:testDebugUnitTest :app:lint -PcameraSideBySide --offline
node tests/navigation.test.js
bash tests/check-ui.sh
```

JUnit covers capture dates, partial file reads, API response validation, safe
errors, including TLS handshake causes. Browser checks cover all five screens at 854×480,
424×240 and 640×480, including full-height sizing and control bounds. These tests
do not replace camera checks for keys, database access, Wi-Fi, login or uploads.

## Installing version 2.0

Version 2.0 now uses version code 13. `-PcameraSideBySide` builds package
`org.bostwickenator.googlephotos.v2`, preserving the installed official package.
The named test APK is `app/build/outputs/apk/debug/stg-uploader-2.0-camera-test.apk`.
Run `bash scripts/deploy-camera.sh` manually to deploy to 192.168.2.9.
Both packages share `PRIVATE/STG`; avoid simultaneous uploads. Original-package
updates require the same signing key as the installed app.
