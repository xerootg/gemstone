# gemstone

gemstone is an Android home screen that behaves like a Zune HD: a black screen, a list of very large
lowercase words, and motion that carries you from one screen to the next. Written in Kotlin
with Jetpack Compose. Licensed under the GNU GPL v3.

![Illustration of the gemstone home menu and quick list](docs/home-illustration.svg)

*An illustration of the home screen; not a screenshot.*

## What it does

- Browse, search and pin apps, shortcuts and contacts.
- Play music and videos from your phone or configured sources, plus podcasts and audiobooks
  from feeds or servers.
- See notifications, calendar events and tasks alongside your pins and playback.
- Open saved places and run configured automation actions.
- Explore optional music and app catalogues, and back up your settings.

Some features need Android permissions, installed apps or accounts on external services.
See the [feature reference](docs/features.txt) for setup, supported sources and limitations.

## Install

Requires Android 9 (API 28) or later.

1. Download `gemstone-<version>.apk` from [GitHub Releases](https://github.com/xerootg/gemstone/releases),
   or add `https://github.com/xerootg/gemstone` to [Obtainium](https://github.com/ImranR98/Obtainium).
2. Install the APK and select gemstone as your home app when Android asks.
3. Grant permissions and configure any services you want to use in settings.

Release and local debug builds use different signing keys. Android cannot update one over
the other; uninstall the existing copy first. Export your settings before switching if needed.
See [installation details](docs/features.txt) for updates and migration from older builds.

## Build

Install JDK 17 and Android SDK platform 36, and set `sdk.dir` in `local.properties` if the SDK
is not already configured in your environment.

```sh
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The project's CI also runs `./gradlew assembleBench testDebugUnitTest lintDebug`.
For implementation details, see the [architecture reference](docs/architecture.txt).

## License and credits

gemstone is licensed under [GNU GPL v3](LICENSE). See [credits and trademarks](docs/credits.txt)
for third-party acknowledgements. This independent project is not affiliated with Microsoft.
