# Life Playlist Downloader

An Android app by Life Mobile Center that organizes playlists and downloads media from authorized sources.
Kotlin, Jetpack Compose, MVVM, Room, WorkManager. Android 8.0 or newer.

## What can be downloaded

| Source | In the app | Downloads |
|---|---|---|
| YouTube playlist | Thumbnails, titles, durations, count, open in YouTube | No. YouTube's rules forbid it. You can link your own original file to a video you made. |
| Internet Archive item | Full playlist | Yes, when the item states a Creative Commons or public domain licence |
| Podcast or video RSS feed | Full playlist | Yes, the files the publisher offers |
| Direct https link to a file | Added to "My links" | Yes, after you confirm you own it or have permission |

`SourcePolicy.kt` blocks YouTube addresses before a download starts and again after redirects.
Removing that would break YouTube's terms and is likely to get the app removed from Google Play.

## Build the APK

**Status:** the source has not yet had a full Android build. The first build may need small fixes.

### With GitHub (nothing to install)

1. Put this project in a GitHub repository.
2. Open **Actions > Build APK** and wait for the green tick.
3. Open the run and download **LifePlaylistDownloader-APK**.

### With Android Studio

1. Open this folder and let Gradle finish syncing.
2. Run the tests: `./gradlew :core:test :app:testDebugUnitTest`
3. Build a test APK: `./gradlew :app:assembleDebug`
   The file is `app/build/outputs/apk/debug/app-debug.apk`.

### Release APK

1. Create a signing key once. Keep a backup: without it you can't update the app.

   ```
   keytool -genkeypair -v -keystore life-playlist.jks -alias life-playlist -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Copy `keystore.properties.example` to `keystore.properties` and fill it in.
3. Run `./gradlew :app:assembleRelease`. The file is `app/build/outputs/apk/release/app-release.apk`.
   For Google Play, run `./gradlew :app:bundleRelease` instead.

Raise `versionCode` in `app/build.gradle.kts` for every update.

## YouTube API key

YouTube playlists need a free key.

1. In [Google Cloud Console](https://console.cloud.google.com/), create a project and turn on **YouTube Data API v3**.
2. Go to **APIs & Services > Credentials > Create credentials > API key**.
3. Restrict the key to YouTube Data API v3 and to the Android app `com.lifemobilecenter.lifeplaylist` with your signing key's SHA-1.
4. Add it in one of two ways:
   - In the app: **Settings > YouTube API key**. It's encrypted on the phone.
   - For all users: put `YOUTUBE_API_KEY=your-key` in `local.properties`, or in a GitHub Actions secret of the same name. A key inside an APK can be extracted, so always restrict it.

## Install on a phone

1. Copy the APK to the phone and open it.
2. If Android asks, allow your browser or file manager to install apps.
3. Tap **Install**, then open **Life Playlist**.
4. To try it without a key, paste `https://archive.org/details/BigBuckBunny_124` and tap **Analyze Playlist**.

If you see "App not installed", remove the older copy first. Copies signed with different keys can't update each other, and removing the app clears its lists.

Files are saved in `Movies/Life Playlist` and `Music/Life Playlist`, or in a folder you choose.
On Android 8 and 9 the default is the app's own folder, which is deleted with the app, so choose a folder there.

## Check on a phone before you publish

- Pause, resume and cancel; turn Wi-Fi off and on during a download
- Close the app during a download; restart the phone
- Save to a chosen folder, including on an SD card
- Play, share and delete a video and an audio file
- Light and dark themes, large text, and a small screen

## Where things are

- `core/`: links, YouTube API, Internet Archive, feeds, the download transfer, and their tests
- `app/data`: database, settings, playlists
- `app/download`: queue, background work, notifications, file storage
- `app/ui`: screens and theme

Poppins is used under the SIL Open Font License 1.1. See `FONT-LICENSE.txt`.
