# Video Shrink

A small, ad-free Android app that makes videos small enough to text.

Share a video to it (or pick one), trim the ends if you like, and tap **Convert**. You get a plain H.264 MP4 that plays on just about anything, including kids' watches and old phones.

## Features

- **Works from the share sheet.** Share a video to **Shrink video**, convert it, view the result, then share it on.
- **Small by default.** 480p at 24 fps, 500 kbps video and 64 kbps audio: roughly 1 MB for 15 seconds.
- **Your defaults.** Change the resolution, frame rate, video bitrate or audio for one video, or tap **Save as defaults** to keep the change. Changing the resolution or frame rate also picks a video bitrate to suit, which you can override.
- **Simple trimming.** Cut a number of seconds from the start, the end or both.
- **Handles phone video.** Portrait clips stay portrait, HDR is converted to normal colour, and small videos are never enlarged.
- **Private.** Everything happens on the phone. No ads, no tracking and no internet access.

Originals are never changed. Keep the app open while it converts, because Android pauses apps in the background.

Requires Android 10 or later.

## Install

### With Obtainium (recommended)

[<img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="54">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/jeffreyparker/video-shrink)

Tap the badge on your phone, or add `https://github.com/jeffreyparker/video-shrink` in [Obtainium](https://github.com/ImranR98/Obtainium). Obtainium installs Video Shrink and keeps it up to date.

### Manually

1. Download the latest `Video-Shrink-x.y.apk` from [Releases](../../releases) on your phone.
2. Open it. If Android asks, allow installs from your browser or file manager.

## Building from source

Open the project in Android Studio, or with JDK 17+ and the Android SDK installed:

```sh
./gradlew installDebug
```

The conversion itself is done by [Media3 Transformer](https://developer.android.com/media/media3/transformer) using the phone's hardware codecs.

`./gradlew connectedDebugAndroidTest` converts sample clips on a connected device or emulator and checks the output. Every push does the same on GitHub, then tries out the release build with `ci/smoke.sh`.

### Releasing

Run the **Release** workflow from the Actions tab with a new version number. It needs one repository secret, `SIGNING_KEY`: a base64-encoded PKCS12 keystore whose alias and passwords are all `videoshrink`. Keep a backup of the keystore, since updates only install over the app if they're signed with the same key.

## License

[MIT](LICENSE)
