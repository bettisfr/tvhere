# TvHere

TvHere is an open TV guide for Android, focused on Italian channels and extendable to the rest of Europe. The interface follows Android’s language settings and is available in English and Italian.

Status: phase 3 of the [feasibility study and work plan](PLAN.md) (in Italian), with the grid of phase 5. The app keeps a copy of the epgshare01 XMLTV guide for Italy on the phone, downloading it only when it changes. On now shows the favorite channels with the program on, its progress and what follows; Grid lays out a day of every channel against time; Channels lists 92 main channels in remote order with a star each. A channel opens its schedule from yesterday to four days ahead, and a program its details, with other airings, a calendar entry and sharing. A filter hides the Sky or DAZN channels. Free-to-air channels with a free live stream from their broadcaster (RaiPlay, Mediaset Infinity, La7Play, TV8, Cielo, Sky TG24 and the Warner Bros. Discovery channel sites) carry a LIVE badge that opens it on the broadcaster's own site or app. Rai and Mediaset channels take their schedules from RaiPlay and Mediaset themselves, a week ahead; the XMLTV guide covers the rest. RaiPlay's streaming-only channels (RaiPlay 1–3, RaiPlay Sport 1–3, Rai 4K, Italiana) are listed too, with schedules from RaiPlay itself.

## Data sources

The guide comes from the Italian XMLTV file of epgshare01, which collects the schedules that broadcasters publish. TvHere downloads it straight to the phone and does not redistribute it. Program details and channel names belong to their broadcasters. [epgshare01](https://epgshare01.online/epgshare01/)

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

## License

This program is free software: you can redistribute it and/or modify it under the terms of the [GNU General Public License version 3](LICENSE) or, at your option, any later version. The bundled Roboto typeface keeps its own licence.
