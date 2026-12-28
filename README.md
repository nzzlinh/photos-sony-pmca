<div align="center">

# Photos

**From your Sony camera straight to Google Photos.**<br>
Set it up once. After that, all you need is Wi-Fi.

[**Download the app**](https://github.com/nzzlinh/photos-sony-pmca/releases/latest) · [How to install](#install-it-once) · [How to use](#use-it-every-day) · [Tiếng Việt](README.vi.md)

![Choosing photos on the camera](docs/screenshots/cursor-selected.png)

</div>

## Why you will like it

- **Everything stays original.** Full-size JPEG and RAW files, never shrunk.
- **One button for today's photos.** The app finds your latest day and uploads what is new.
- **It remembers.** Photos already uploaded are marked and hidden, so you do not send them again.
- **It keeps going.** If Wi-Fi drops for a moment, the app waits, reconnects and continues.
- **Made for camera buttons.** Browse thousands of photos with the wheel and dial.
- **Private by design.** The app can only *add* photos. It cannot see, change or delete anything in your Google Photos.
- **Free and open source.**

| Upload today | Choose photos | Watch it go |
|:---:|:---:|:---:|
| ![](docs/screenshots/menu.png) | ![](docs/screenshots/gallery.png) | ![](docs/screenshots/uploading.png) |

## What you need

- A Sony camera that supports *PlayMemories Camera Apps*. [Check your model](https://openmemories.readthedocs.io/devices.html):
  it needs a ✔ under *App Support*. Tested on the **a6000**; other
  models may work but have not been tried.
- A Wi-Fi network and a Google account.
- A Windows or Mac computer and a USB cable, **only for installing**.

## Install it once

1. On the computer, download **pmca-gui** from [this page](https://github.com/ma1co/Sony-PMCA-RE/releases/latest): the `.exe` for Windows, the `.dmg` for Mac.
2. Download **Photos.apk** from [the latest release](https://github.com/nzzlinh/photos-sony-pmca/releases/latest).
3. Turn on the camera and connect it with the USB cable. If the camera asks, choose *Mass Storage*.
4. Open pmca-gui and go to the **Install app** tab. Choose **Select an apk**, click **Open apk...** and pick `Photos.apk`.
5. Click **Install selected app** and wait until it says the task is complete. Leave the cable connected meanwhile.

On the camera, press **MENU**, open **Application List** and start **Photos**.

> Installing apps this way is not supported by Sony. It does not replace the camera's firmware, but you do it at your
> own risk. Charge the battery first.

## Sign in once

![Three steps: scan the camera, sign in, photograph the phone](docs/images/sign-in.svg)

First connect the camera to Wi-Fi: **Settings → Wi-Fi network**. Then choose **Sign in with phone**.

1. **Scan** the code on the camera screen with your phone.
2. **Sign in** to Google on the phone and allow access. The phone now shows a code.
3. **Press OK** on the camera, fit the phone's code in the frame and press the shutter.

Your Google password never touches the camera.

## Use it every day

1. Open **Photos** and choose **Start scanning**. This takes a few seconds.
2. Choose **Upload photos** for your latest day, or **Choose photos** to pick them yourself.
3. Wait for **photos backed up**. Leave the app open until then.

![What each button does while choosing photos](docs/images/controls.svg)

The number next to **C1: Upload** always shows how many photos will be sent.

## Questions

<details><summary><b>Will C2 (the trash button) delete my photos?</b></summary>

No. In this app it only clears your ticks. Photos leave the card only if you turn on *Delete files after upload* in the
settings, which is off at first.
</details>
<details><summary><b>Google says it has not verified this app. Is that normal?</b></summary>

Google shows this for apps it has not finished reviewing. The app asks for one permission only: adding photos to your
library. Its [privacy policy](https://nzzlinh.github.io/photos-login/privacy.html) explains how data is handled.
Continue only if you are comfortable with that.
</details>
<details><summary><b>How long does an upload take?</b></summary>

On an a6000 with good Wi-Fi, about 12 to 15 seconds for a RAW file and 3 seconds for a JPEG. Staying close to the
router helps.
</details>
<details><summary><b>Do the photos use my Google storage?</b></summary>

Yes. They are stored in original quality, so they count toward your Google storage. RAW files are large; you can leave them
out with **Settings → Include RAW**.
</details>
<details><summary><b>The camera cannot read the phone's code.</b></summary>

Set the image quality to JPEG or RAW+JPEG, turn up the phone's brightness, avoid reflections and fill the frame with the code.
</details>
<details><summary><b>I formatted the memory card and have to sign in again.</b></summary>

The sign-in and the list of uploaded photos are stored on the card, so formatting removes both. Sign in again as above.
</details>
<details><summary><b>Can someone with my card use my sign-in?</b></summary>

They could add photos to your library, but not see it. If you lose the card, remove the app's access on
[your Google account page](https://myaccount.google.com/connections).
</details>

Something else? [Ask here](https://github.com/nzzlinh/photos-login/issues). If something fails, the file
`PRIVATE/STG/LOG.TXT` on the card helps to find out why. Never share `C.DAT` from the same folder: it holds your sign-in.

## For developers

The app is Java for Android 2.3.7 with a small web interface, built with JDK 8 and Android SDK 23:

```bash
bash gradlew :app:assembleDebug :app:testDebugUnitTest
```

You need your own Google OAuth client. See [Development](docs/DEVELOPMENT.md) for the setup, how uploads work and all
checks, and [Camera UI](docs/frontend-handover.md) for the interface.

## Credits

Based on [STGUploader](https://github.com/Bostwickenator/STGUploader) by Alexander Gee and made possible by
[Sony-PMCA-RE and OpenMemories](https://github.com/ma1co/Sony-PMCA-RE) by ma1co. [MIT license](LICENSE.txt).

Not affiliated with or endorsed by Sony or Google.
