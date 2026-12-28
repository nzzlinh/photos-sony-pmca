# Development

## Building

Use JDK 8, Android SDK Platform 23, and Android Build Tools 28.0.3.
The Gradle wrapper uses 4.10.1, compatible with Android Gradle Plugin 3.3.2.
Set `JAVA_HOME` to your JDK and `sdk.dir` in an untracked `local.properties`
to your Android SDK directory.

```bash
bash gradlew :app:assembleDebug :app:testDebugUnitTest
bash gradlew :app:lint
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. Add `-PcameraSideBySide` to build it as a separate
package that can be installed next to the released app.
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

A RAW file of 24 MB took 12 to 15 seconds on an a6000 over home Wi-Fi (1.6 to 2.1 MB/s). The app runs on a single
core of the camera, which is then the limit. Logs in `PRIVATE/STG/LOG.TXT` give timings, buffer sizes and processor
load for every photo.

## More

- [Camera UI, uploads and checks](frontend-handover.md)
- `web/photos-login` is the page the phone opens to sign in; it is published with GitHub Pages.
- `tests/check-camera-api.py` compares the APK with the framework of a camera firmware you supply, because old Android
  versions lack many classes and methods.
