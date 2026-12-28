# Photos for Sony cameras

Uploads photos straight from a Sony camera to Google Photos, in original quality. It runs on cameras that
support PlayMemories Camera Apps, using [Sony-PMCA-RE](https://github.com/ma1co/Sony-PMCA-RE), and is tested on the
a6000 with firmware 3.21.

![Choosing photos on the camera](docs/screenshots/cursor-selected.png)

Based on [STGUploader](https://github.com/Bostwickenator/STGUploader) by Alexander Gee, under the
[MIT license](LICENSE.txt). Not affiliated with Sony or Google.

## Local development

Use JDK 8, Android SDK Platform 23, and Android Build Tools 28.0.3.
The Gradle wrapper uses 4.10.1, compatible with Android Gradle Plugin 3.3.2.
Set `JAVA_HOME` to your JDK and `sdk.dir` in an untracked `local.properties`
to your Android SDK directory.

For the repository-local tools installed in this checkout:

```bash
source env.local.sh
bash gradlew :app:assembleDebug :app:testDebugUnitTest
bash gradlew :app:lint
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`.
JUnit tests cover capture dates, 3,000-file cache reuse and invalidation, media
filtering, resumable upload integrity/recovery, response validation and safe errors. Camera behavior still needs hardware testing.

Create the ignored file
`app/src/main/java/org/bostwickenator/googlephotos/AuthCreds.java`:

```java
package org.bostwickenator.googlephotos;

public final class AuthCreds {
    public static final String CLIENT_ID = "";
    public static final String CLIENT_SECRET = "";
}
```

Empty values allow compilation only. Use a Google **Web application** OAuth client
whose redirect URI is the published `web/photos-login` page, and set the same
client ID in `web/photos-login/app.js` and page address in `SignInRequest.java`.
Do not commit the secret.

## Sign in

1. Connect the camera to Wi-Fi, open Photos and choose **Sign in with phone**.
2. Scan the code on the camera with your phone and sign in to Google.
3. Press OK on the camera and photograph the code the phone shows.

The image quality must be JPEG or RAW+JPEG. The sign-in is stored on the memory
card, so formatting the card signs you out.

## Large photo libraries

The card is read only after **Start scanning** (or **Scan again**) on Home, and
reading stops when you press MENU or leave the app. A scan lists `DCIM` by name,
plus the clip folders when videos are enabled. Capture dates are kept in
`PRIVATE/STG/DATES.IDX` on the card, so later scans read only the newest rows of
the camera's photo database. Deleting that file is safe; the next scan rebuilds it.
Timings are recorded in `PRIVATE/STG/LOG.TXT`.

## Upload performance

**Fast upload** (Settings, on by default) sends each photo in one request over the
camera's own TLS connection, reading the memory card while it sends. It turns
itself off if the camera restarts during an upload. The next photo is
sent while Google still answers for the previous one. When it is off or fails, uploads work as follows.

Uploads use native HTTPS with ordinary buffered requests. Files that fit the
memory budget use a single direct upload, skipping resumable session setup.
Larger files use resumable blocks up to 6 MiB, capped at one quarter of available
Java heap. Slow requests and recovery reduce the block size. A failed direct
network request falls back to resumable upload before creating any media item.

Logs report actual heap budget, request timings, accepted bytes, and whole-file
time including media confirmation. Settings → More offers fresh connections
and a smaller 2 MiB limit for comparison, plus an opt-in raw stream for large
photos. The raw stream uses the legacy manual chunked header and falls back to
resumable upload after a network failure. Camera speed and stability still need
hardware verification. See [Google's upload protocol](https://developers.google.com/photos/library/guides/upload-media).

## Camera UI

The interface opens directly to Sync Today, Select Photos, and Settings.
Sync Today uses the latest capture date in the camera photo database and skips
already uploaded files; it never uses the camera current-time API. Select Photos
hides already uploaded files by default. The wheel moves photo by photo, the top
dial by page, the D-pad by photo or row, and PLAY jumps to the next day. OK ticks a
photo, Fn the whole day, and C2 ticks all new photos or clears the ticks. AEL
switches between New and All, and C1 uploads the ticked photos. Small embedded thumbnails load in the background for
the visible page and the next one, and are cached in memory. Menu returns or requests a stop.

See [the front-end handover](docs/frontend-handover.md) for the implementation,
backend limitations, and validation commands. Google Photos remains the current
backend; Rclone integration is deferred.
