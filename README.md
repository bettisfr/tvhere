<p align="center">
  <img src="docs/logo.png" width="180" alt="TvHere logo">
</p>

<h1 align="center">TvHere</h1>

<p align="center"><b>What is on TV, now and in the coming days.</b></p>

<p align="center">
  <a href="https://github.com/bettisfr/tvhere/releases/latest/download/TvHere.apk"><img src="docs/download.png" width="260" alt="Download the APK"></a>
</p>

<p align="center">
  <sub>Android 8 or later · less than 1 MB · English and Italian · free, no ads, no account</sub>
</p>

<p align="center">
  <img src="docs/screenshots/grid.png" width="31%" alt="The programme grid with all channels side by side">
  <img src="docs/screenshots/now.png" width="31%" alt="What is on now on the favorite channels">
  <img src="docs/screenshots/channel.png" width="31%" alt="The schedule of one channel for the day">
</p>

TvHere is a small app I make in my spare time and share as it is. If it is useful to you too, help yourself.

## Install

1. [Download the APK](https://github.com/bettisfr/tvhere/releases/latest/download/TvHere.apk) on your phone and open it.
2. If Android asks, allow your browser to install apps.
3. That’s it. The app tells you when a new version is out.

Prefer [Obtainium](https://github.com/ImranR98/Obtainium)? Add `https://github.com/bettisfr/tvhere`. Older versions are in the [releases](https://github.com/bettisfr/tvhere/releases).

## What it does

- **Grid**: all the channels side by side, day by day
- **On now**: what your favorite channels are showing, and what comes next
- **Channels**: the full schedule of each one
- **Search**: by title, genre, actor, director or description
- **Reminders**: a notification before a programme, or every time a series airs
- **Live and replay**: links to the broadcaster’s own site or app, where available
- **Other countries**: Italy is the default, and you can pick another guide

The [guide](docs/guide.md) covers every feature in detail.

## Data

Listings come from RaiPlay, Mediaset and epgshare01. They belong to their broadcasters; TvHere only shows them. See [data sources and credits](docs/guide.md#data-sources).

## Feedback

Something wrong, or an idea? [Open an issue](https://github.com/bettisfr/tvhere/issues/new). For a bug, add your phone model, Android version and app version.

## Build it yourself

You need JDK 17 and Android SDK Platform 35.

```sh
git clone https://github.com/bettisfr/tvhere.git
cd tvhere
./gradlew :app:installDebug
```

The debug build installs beside the released app, with its own data. More in the [guide](docs/guide.md#build-and-run).

## The Here apps

<table>
  <tr>
    <td align="center" width="200"><a href="https://github.com/bettisfr/skyhere"><img src="https://raw.githubusercontent.com/bettisfr/skyhere/main/docs/logo.png" width="72" alt=""><br><b>SkyHere</b></a><br><sub>Weather, sky and earthquakes for the place you are in.</sub></td>
    <td align="center" width="200"><a href="https://github.com/bettisfr/fuelhere"><img src="https://raw.githubusercontent.com/bettisfr/fuelhere/main/docs/logo.png" width="72" alt=""><br><b>FuelHere</b></a><br><sub>Fuel prices around you, on a map.</sub></td>
  </tr>
</table>

## License

[GNU GPL v3](LICENSE) or later. Bundled third-party components keep their own licenses.
