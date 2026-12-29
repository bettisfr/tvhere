# TvHere

TvHere is an open TV guide for Android, with an enhanced Italian guide and XMLTV guides for other countries. The interface follows Android’s language settings and is available in English and Italian.

## Features

Italy is selected by default. Choose a different country or territory in Settings → Guide country. Each guide has its own local cache and favorites. Settings → Clear cache deletes the saved guides and pictures of every country; favorites, reminders and settings are kept. International guides use the feed’s channel list and listings. Verified live links are currently available in the Italian catalog. See the [work plan](PLAN.md) for future features.

- **On now** shows favorites, progress and the next program. Swipe sideways to switch between current and upcoming programs.
- **Search** finds current and upcoming programs by title, episode, description, channel, genre, actor or director across visible channels. Tap a grouped title to select a broadcast.
- **Replay** opens the official RaiPlay or Mediaset Infinity video when the broadcaster supplies a link and marks the video available. Access depends on the broadcaster.
- **Grid** shows a day across channels. Keep scrolling sideways to move into the next or previous day. Enable favorites only in Filters, or hide individual channels and packages in Grid and Channels. On now keeps your favorites.
- **Channels** opens daily schedules from two days ago through the next seven days, subject to availability. Swipe sideways to change day. Program details include other airings, calendar and sharing actions. LIVE opens the broadcaster’s site or app.
- **Refresh** with the toolbar button or pull down at the top of On now or Channels. Opening the app shows the saved guide, then checks it for changes; the RaiPlay and Mediaset schedules are downloaded again after six hours, or at once with Refresh. Cached listings remain available offline.

## Reminders

Tap the bell in an upcoming program to receive a notification 5, 10, 15 or 30 minutes beforehand. The bell tab lists single reminders and series separately. Tap an entry to edit or delete it. Series match by channel and title, including repeats, starting with the selected airing. New episodes depend on guide updates, including background checks. Single reminders keep the selected start time.

Settings → Notifications lets you pause reminders, choose a default lead time and check background access. Android can delay alarms without exact alarm access. Reminders are rescheduled after reboot or app updates. While series reminders are active, Android also checks their countries’ guides in the background about every six hours when a network is available. Android may defer these checks; opening the app still refreshes the guide immediately.

## Data sources

When the guide lacks artwork for a recognized NOVE show, TvHere requests the cover from its official program page. TvHere prefers current listings from RaiPlay and Mediaset when available. It keeps cached listings outside the time intervals received from these broadcasters. Other channels and fallback listings come from the Italian XMLTV file of epgshare01, which collects the schedules that broadcasters publish. TvHere downloads it straight to the phone and does not redistribute it. Program details and channel names belong to their broadcasters. [epgshare01](https://epgshare01.online/epgshare01/)

## Build and run

Use JDK 17 and Android SDK Platform 35. The app runs on Android 8.0 (API 26) or later. Set `ANDROID_HOME` to your SDK directory or open the project in Android Studio to configure it.

```sh
./gradlew test :app:assembleDebug
```

The debug build installs as **TvHere Debug** (`it.tvhere.app.debug`) and can run beside a release build (`it.tvhere.app`). To build and install Debug on every connected device and running emulator:

```sh
./gradlew :app:installDebug
```

The app bundles the Roboto typeface. [Roboto](https://github.com/googlefonts/roboto-classic) · [SIL Open Font License](app/src/main/assets/licenses/roboto.txt)

## Release build

Run `./gradlew :app:assembleRelease` with `TVHERE_KEYSTORE` pointing to the release keystore and `TVHERE_STORE_PASSWORD`, `TVHERE_KEY_ALIAS` and `TVHERE_KEY_PASSWORD` set in the environment. Without a keystore Gradle produces an unsigned APK. Verify the signed APK with `apksigner verify` and use the asset name `TvHere.apk` on GitHub Releases.

## License

This program is free software: you can redistribute it and/or modify it under the terms of the [GNU General Public License version 3](LICENSE) or, at your option, any later version. The bundled Roboto typeface keeps its own licence.
