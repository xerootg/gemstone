# Zune Launcher

An Android home screen that behaves like a Zune HD: a black screen, a list of very large
lowercase words, and motion that carries you from one screen to the next. Written in Kotlin
with Jetpack Compose. Licensed under the GNU GPL v3.

## What works

- **Home**: the main menu, with the quick list (pins and history) shrunk at the left edge.
  Swipe right or tap it to bring it forward. Pull the menu down to open notifications.
- **Apps**: every launchable app across profiles, grouped by letter. Tap a letter tile for the
  jump list, type in the search row to filter, long-press for pin, app info and uninstall.
- **Contacts**: all and favorites as a twist list. A contact opens to call, text and email
  rows. Calling opens the dialer with the number filled in; it never dials by itself.
- **Phone**: opens the dialer.
- **Settings**: default home, theme (follows the system, dark, light), accent colour, icons.

Music, videos and podcasts are on the menu but greyed out until they are built. The plan is
built-in players for local files, plus Navidrome (Subsonic API), Audiobookshelf and gpodder
sync as sources.

## The motion framework

Everything in `motion/` and `ui/Components.kt` exists to make screens move the Zune way, so
that a new screen gets the behaviour by declaring what its parts are:

- `ZuneNavigator` / `ZuneNavHost`: a back stack driven by one clock. Both screens stay on
  screen during a transition and each element animates itself.
- `Modifier.zuneItem(slot)`: an element that leaves and arrives in turn, top of the screen
  first, with the turnstile swing.
- `GiantHeader`: the cropped title. It is the tapped menu word, which flies from its place in
  the menu and flies back when you leave. Tapping it goes back.
- `ZunePivot`: the twist strip of section names over swipeable pages.
- `Modifier.zunePress`: the press response (the element sinks; no ripple).

No Material components are used.

## Building

```
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Needs the Android SDK with platform 36; put its path in `local.properties` as `sdk.dir=...`.

## Credits

- Typeface: [Selawik](https://github.com/microsoft/Selawik) by Microsoft, under the SIL Open
  Font License 1.1 (`third_party/selawik/LICENSE.txt`).
- Launcher plumbing (profile-aware app listing, package visibility, opening the notification
  shade) follows the approach of [Olauncher](https://github.com/tanujnotes/Olauncher), GPL v3.

This project is not affiliated with Microsoft. Zune is a trademark of Microsoft.
