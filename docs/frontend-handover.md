# Camera UI implementation

Preview screenshots use synthetic test files and telemetry, not live camera data.

![Main menu](screenshots/menu.png)
![Manual selector](screenshots/gallery.png)
![Upload settings](screenshots/settings.png)

The handover specification is implemented as bundled ES5 HTML/CSS/JavaScript in
`app/src/main/assets/ui/`. `MainActivity` hosts the 854×480 landscape surface,
forwards Sony scan codes and standard Android D-pad keys, and adapts the existing
scanner, upload records, settings, authentication, and Google Photos transport.
The menu is the launcher; authorization is requested when an upload starts.
Android 6+ requests storage access before scanning; camera Android 2.3 continues
to use its install-time permissions.
Existing native login, Wi-Fi, and advanced settings screens remain available.

## Implemented behavior

- Two-by-two menu with actual on-card, new, and synced counts.
- Four-column, three-row gallery pages, at most 12 lightweight file tiles in the
  DOM. No full-resolution image decoding. Center/OK toggles the focused photo;
  focus the Upload footer action and press OK to send the selection.
- Fn selects all unuploaded files; C1 toggles the new-only filter. Footer actions
  paginate. Arrows navigate rows without crossing their horizontal boundaries.
  Menu and settings navigation wrap; the gallery moves between tiles and footer.
- RAW and Wi-Fi keep-alive settings persist through the existing settings store.
  More options retains the original video, delete-after-upload, and history controls.
- Network and authorization stages, active filename, completed-file progress,
  and average completed MB/s reflect actual operations. No simulated handshake.
- Stop requests wait for the current authentication/upload request. Successfully
  completed files retain the existing recording/deletion behavior before stopping.
  Another batch cannot start until the current worker finishes.
- Exit returns to the camera. Keep-alive controls whether Wi-Fi is disabled on exit.

## Deliberate backend and hardware limits

Google Photos remains the destination; Rclone is displayed as planned, not active.
The current transport exposes no byte callbacks or interrupt/timeout controls, so
live speed and ETA are unavailable and cancellation is cooperative between files.
HTTP/cloud correctness and OAuth compatibility are unchanged and need live testing.
The backend currently treats a successful `httpPhotoPost` return as a completed
upload; this UI does not introduce additional response validation.

The background uses a bundled CSS landscape gradient, without a live camera feed.
Glass panels use translucent fallback backgrounds: Gingerbread does not implement
backdrop blur. Compact file tiles fit the fixed viewport; they are placeholders,
not 4:3 decoded thumbnails. Focus uses an inset 3px yellow ring to avoid layout shifts.
The boolean `scrollIntoView(false)` replaces the newer options-object signature.
Local URL callbacks replace JavaScript-to-Java interfaces, avoiding pre-17 reflection
exposure. The UI blocks network navigation and loads no remote assets.

## Validation

```bash
source env.local.sh
bash gradlew :app:assembleDebug :app:testDebugUnitTest :app:lint
node tests/navigation.test.js
bash tests/check-ui.sh
```

`check-ui.sh` uses installed Brave by default; set `BROWSER` to another Chromium
executable. Its fixtures exist only in the test preview. Screenshots and output are
ignored under `.tools/ui-preview/`. The host uses a device-width viewport with wide-viewport and overview scaling
disabled. CSS zoom fits the 854×480 design to the actual document dimensions,
including smaller logical viewports on camera WebViews. Sizing runs on page load,
resize, and the native page-finished callback. Browser checks cover selection, filtering,
empty cards, settings actions, cancellation, errors, and the visible bounds of
every control on all five screens at 854×480 and 424×240.
The JVM test task currently has no source tests. Modern browser checks do not
substitute for Gingerbread WebView or camera tests: verify focus contrast, physical
keys, SD access, power behavior, authentication, and real uploads on the a6000.

## Installing version 2.0 on a camera

Version 2.0 uses version code 10. The locally built debug APK is signed with this
checkout's debug key, not the original author's release key. Android cannot
update an installed official release with that different signing certificate.
PMCA's `Communication error 100: Error completed` is a generic failure; signature
mismatch is a candidate when the original app is already installed, not a confirmed
camera diagnosis.

For a test installation that preserves the original app:

```bash
source env.local.sh
bash gradlew :app:assembleDebug -PcameraSideBySide
```

This builds `org.bostwickenator.googlephotos.v2`, still version 2.0. During this
setup, named copies are available under `app/build/outputs/apk/debug/`:
`stg-uploader-2.0-camera-test.apk` (separate package) and `stg-uploader-2.0.apk`
(original package ID). Both apps use the existing `PRIVATE/STG` storage directory;
avoid simultaneous uploads. No camera apps have been removed automatically.

The original-package APK requires either the same installed signing key or removal
of the old package before installation. Preserve settings and upload history before
removing an app. OAuth client credentials recovered from an APK cannot recover its
private APK signing key. If the separate package also fails, obtain the camera's
Android Package Manager/logcat error; the PMCA summary alone does not identify it.
