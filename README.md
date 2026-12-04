# Zune Launcher

An Android home screen that behaves like a Zune HD: a black screen, a list of very large
lowercase words, and motion that carries you from one screen to the next. Written in Kotlin
with Jetpack Compose. Licensed under the GNU GPL v3.

## What works

- **Home**: the main menu, with the quick list (pins and history) shrunk at the left edge.
  Swipe right or tap it to bring it forward. Pull the menu down to open notifications.
- **Apps**: every launchable app across profiles, grouped by letter. Drag along the index on
  the right edge to run through the alphabet, tap a letter tile for the letter picker, type
  in the search row to filter, long-press for pin, app info and uninstall.
- **Notifications**: with notification access allowed, each app's row carries its own newest
  notification, and apps with something new are listed first on the quick list. Tapping
  opens the notification; long-press can clear them.
- **Contacts**: all and favorites as a twist list. A contact opens to call, text and email
  rows. Calling opens the dialer with the number filled in; it never dials by itself.
- **Phone**: opens the dialer.
- **Settings**: default home, theme (follows the system, dark, light), accent colour, icons.

Music, videos and podcasts are on the menu but greyed out until they are built. The plan is
built-in players for local files, plus Navidrome (Subsonic API), Audiobookshelf, gpodder
sync, and Jellyfin for films and television as sources.

## Media engine

Playback, queue and library live in `media/` with no screens yet; the music and video screens
will only read from it. Every place media comes from implements one small interface,
`MediaSource`: list artists, albums (all or by artist), tracks (all, or within an artist,
album or genre), genres and videos, plus whether access is granted and a revision number that
goes up when the content changes. Every item carries a `MediaId` of source, kind and key, so
the same album number from two sources never collides, and tracks and videos carry a playable
URI and an artwork reference as plain strings. Local files through MediaStore are the first
source; servers slot in beside it without touching the player. Lists come back whole, with no
paging: fine for a phone's files, but a server library of tens of thousands of tracks will need
the interface to grow paging or limits when the first server source lands.

`Playback` is the one object screens use to play things: it exposes the current item, play
state, position, duration, queue, shuffle and repeat as `StateFlow`s and sends commands to a
Media3 `MediaSessionService`, which keeps music going in the background with the system media
controls, headset buttons, audio focus and pausing when headphones are pulled out.

## The motion framework

Everything in `motion/` and `ui/Components.kt` exists to make screens move the Zune HD way,
so that a new screen gets the behaviour by declaring what its parts are. Timings and
distances follow the device: durations are counted in frames at 60 per second, distances in
units of a canvas 272 wide, and movement is in depth (things arrive from behind and leave
toward you), not sideways.

- `ZuneMotion` / `Settle`: the frame counts and the fast-start, long-settle easing.
- `ZuneNavigator` / `ZuneNavHost`: a back stack driven by one clock. Forward takes 29 frames,
  back 19; both screens stay on screen and each element animates itself.
- `GiantHeader`: the tapped menu word, grown to 3.75 times its size, dimmed, behind the top of
  the page and cropped by the screen. It flies from the word's place and back, and grows on
  and fades out when you go a level deeper.
- `Modifier.zuneContent()`: the page body, which rises out of the depth on the way in and
  drops back on the way out.
- `ZunePivot`: the twist strip of section names over swipeable pages.
- `Modifier.zunePress`: a highlight while held that fades on release; nothing moves.
- Context menu and letter picker overlays with their own short arrivals.

No Material components are used.

## Install

Releases are published on GitHub, and the easiest way to get them and keep them updated is
[Obtainium](https://github.com/ImranR98/Obtainium): tap **Add App**, paste
`https://github.com/xerootg/zune-launcher` as the source URL, and tap **Add**. Obtainium
installs the APK from the newest release and offers each new one as an update. You can also
download `zune-launcher-<version>.apk` from the
[releases page](https://github.com/xerootg/zune-launcher/releases) yourself.

Release builds are signed with the project's release key, and a build you make yourself is
signed with your local debug key. Android will not update an app across different keys, so
if a debug build is installed, uninstall it once before installing a release (and the other
way round).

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
