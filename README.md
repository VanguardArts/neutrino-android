# Neutrino for Android

A private music player for the music on your phone. It is the companion of
[Neutrino for the desktop](https://github.com/VanguardArts/neutrino), made by
[Vanguard Arts SRL](https://vanguardarts.vip/).

[![License: GPL-3.0-or-later](https://img.shields.io/badge/license-GPL--3.0--or--later-blue.svg)](LICENSE)

Your music never leaves your phone: there is no account, no server and no
tracking. Neutrino goes online only to look for its own updates, which you can
turn off.

> **Status: feature complete.** No new features are planned. Neutrino still gets
> fixes for bugs, security problems and new Android versions.

## Screenshots

| Songs | Now playing | Lyrics that follow the song |
| --- | --- | --- |
| ![List of songs with the player below](docs/screenshots/songs.png) | ![Player with a large cover](docs/screenshots/now-playing.png) | ![Lyrics with the current line marked](docs/screenshots/lyrics.png) |

| Folders | Playlists | Albums, dark theme | Equalizer |
| --- | --- | --- | --- |
| ![Folders with music](docs/screenshots/folders.png) | ![Favorites, recently added, most played and a playlist](docs/screenshots/playlists.png) | ![Grid of album covers in the dark theme](docs/screenshots/albums-dark.png) | ![Ten equalizer bands](docs/screenshots/equalizer.png) |

<sub>Neutrino 1.2.0 on Android 14, with made-up sample music.</sub>

## Features

- **Library:** songs, albums and artists, with search and sorting. New music
  shows up by itself.
- **Folders:** browse the folders with music on the phone and its memory card, and
  play a folder with everything in it. Ringtones, recordings and podcasts that
  Android does not count as music are left out.
- **Playback:** with the screen off, from the lock screen, and with headset
  buttons. Pauses for calls and when headphones are unplugged.
- **Queue:** play next, add to queue, drag to reorder, shuffle and repeat. The
  queue and the place in the song are remembered.
- **Playlists:** create, reorder, and import or export M3U files. Songs in a
  playlist from a computer are matched with the files on the phone.
- **Favorites, recently added and most played**, kept by themselves.
- **Lyrics:** from the file's tags or an `.lrc` file next to it. Lyrics with time
  stamps follow the song.
- **Equalizer:** ten bands, with the presets of the desktop app.
- **Even volume:** uses the ReplayGain tags in your files, by song or by album.
- **Android Auto:** playlists, albums, artists and folders on the car's screen,
  with search, shuffle, repeat and favorites. See [In the car](#in-the-car).
- **Home screen widget**, and **Open with Neutrino** in file managers.
- **Back up and restore** playlists and settings in one file.
- **Sleep timer**, light and dark themes.
- **Updates:** an Update button appears when there is a new version.

Not included: tag editing, a visualizer and syncing with the desktop.

## Install

You need Android 10 or newer. Neutrino is not on Google Play.

1. On your phone, download `Neutrino-<version>.apk` from the
   [latest release](https://github.com/VanguardArts/neutrino-android/releases/latest).
2. Open it, and allow your browser or file manager to install apps when Android
   asks. Google Play Protect may warn that it does not know the app.
3. Open Neutrino and allow access to your music.

The app is signed by us. To check a download, run
`apksigner verify --print-certs Neutrino-<version>.apk`; the SHA-256 digest of the
certificate must be the one in [scripts/certificate.sha256](scripts/certificate.sha256).

## In the car

Android Auto hides apps that do not come from Google Play until you allow them
once:

1. On your phone, open **Settings** and search for **Android Auto**.
2. Scroll down to **Version** and tap it until Android Auto offers the developer
   settings. Accept.
3. Open the menu **⋮ → Developer settings** and turn on **Unknown sources**.
4. Connect to the car again. If Neutrino is not there, look under **Customize
   launcher** in the Android Auto settings.

The names can differ a little between phones. Open Neutrino on the phone once
before you drive, and allow access to your music.

## Update

Neutrino looks for a new version when you open it, and shows an **Update** button.
Tap it to read what is new and install it. Android may ask you to confirm, and the
first time to allow Neutrino to install apps. Playlists and settings are kept.

You can also check under **Settings → Updates**, or install a newer APK over the
old one.

## Uninstall

> ⚠️ **Make a backup first.** Uninstalling deletes your playlists, favorites and
> settings. Choose **Settings → Back up to a file**, and keep the file somewhere
> else. Your music files are not touched.

Hold the Neutrino icon, then choose **App info → Uninstall**.

## Formats

Android indexes and decodes the files, so the formats depend on the phone. MP3,
AAC, FLAC, Ogg Vorbis, Opus and WAV play on all phones. ALAC plays only on some.
WavPack and Monkey's Audio do not play.

## Privacy

Neutrino has no accounts, ads or tracking. It counts how often you listen to a
song, for the Most played list; the counts stay on your phone, and you can clear
them in that list's menu. Playlists and settings are left out of
cloud backups; they move only when you copy one phone directly to another.

Android Auto, the system, and apps that you let read your music can see the
library and control playback. Other apps cannot see it.

The only thing it does online is look for its own updates. When you open the app,
at most every six hours, it downloads the small file `latest.json` from this
repository's releases. Nothing about you, your phone or your music is sent, but
GitHub sees your IP address, as with any download. You can turn this off under
**Settings → Updates**.

## Contributing

Bug reports and ideas are welcome in the
[issues](https://github.com/VanguardArts/neutrino-android/issues). Please run the
tests and checks below before sending a change.

## Build from source

You need JDK 21 and the Android SDK (platform 37). Point `ANDROID_HOME` or
`local.properties` to the SDK.

```bash
./gradlew testDebugUnitTest lintDebug   # tests and checks
./gradlew installDebug                  # for development
./gradlew assemblePreview               # the release build, signed for trying out
```

Builds you sign yourself cannot be updated by the releases here, because Android
requires the same signature. `scripts/release.sh` makes the published files and
needs our signing key.

`core/` has the rules shared with the desktop app, without any Android code;
`data/` reads the phone's music, keeps playlists and settings, and gets updates; `playback/` is
the service that plays; `ui/` has the screens.

## License

[GPL-3.0-or-later](LICENSE) © 2026–2027 Vanguard Arts SRL. See
[NOTICE.md](NOTICE.md) for the libraries used.

## Vanguard Arts

Neutrino is made by **Vanguard Arts SRL**.

- **Website:** https://vanguardarts.vip/
- **Contact and support:** https://vanguardarts.vip/contact
