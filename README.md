# STGUploader
A tool that allows you to upload photos directly from your camera to Google Photos. This runs on Sony cameras using the [Sony-PMCA-RE framework](https://github.com/ma1co/Sony-PMCA-RE).
Check the [offical website](https://www.stg-uploader.xyz/) for more infomation.

![Screenshot](https://www.stg-uploader.xyz/screenshot1.png "Screenshot 1")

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

Empty values allow compilation only. Configure your own OAuth credentials
locally before testing login and uploads. Do not commit credentials.

## Large photo libraries

Scanning traverses the card once and reads Sony capture dates in bulk when the
provider supports it. A disposable private date index reuses unchanged photos
on later scans, including after restarting the app. New or changed files are
indexed again; missing dates and corrupt caches are retried. Scan timings and
cache/metadata counters are recorded in `PRIVATE/STG/LOG.TXT` for camera profiling.

## Upload performance

Uploads use bounded resumable requests through the native HTTPS path, avoiding
the streaming paths active during observed camera resets. Adaptive blocks grow
from 256 KB toward 2 MB, allow connection reuse and report accepted-byte progress.
Logs separate connection, copying and response timings. Settings → More provides
optional fresh connections and a 4 MB cap for manual comparison. Actual throughput
and firmware stability require camera measurements.

## Camera UI

The interface opens directly to Sync Today, Select Photos, and Settings.
Sync Today uses the latest capture date in the camera photo database and skips
already uploaded files; it never uses the camera current-time API. Use the D-pad to navigate and center/OK to activate. In the
gallery, OK toggles a photo, Fn selects new files, and C1 changes the filter;
focus the Upload action to send your selection. Menu returns or requests a stop.

See [the front-end handover](docs/frontend-handover.md) for the implementation,
backend limitations, and validation commands. Google Photos remains the current
backend; Rclone integration is deferred.
