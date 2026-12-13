# TvHere

TvHere is an open TV guide for Android, focused on Italian channels and extendable to the rest of Europe. The interface follows Android’s language settings and is available in English and Italian.

Status: phase 2 of the [feasibility study and work plan](PLAN.md) (in Italian). The app keeps a copy of the epgshare01 XMLTV guide for Italy on the phone, downloading it only when it changes, and lists 92 main channels in remote order (free-to-air by channel number, then Sky and DAZN) with what each is showing now. The On now view and each channel's schedule come next.

## Data sources

The guide comes from the Italian XMLTV file of epgshare01, which collects the schedules that broadcasters publish. TvHere downloads it straight to the phone and does not redistribute it. Programme details and channel names belong to their broadcasters. [epgshare01](https://epgshare01.online/epgshare01/)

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
