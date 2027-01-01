# Neutrino for Android

A private music player for the music on your phone. It is the companion of
[Neutrino for the desktop](https://github.com/VanguardArts/neutrino), made by
[Vanguard Arts SRL](https://vanguardarts.vip/).

**Status:** version 1.0.0 is in development and has not been released.

## Features

- **Library:** songs, albums and artists, with search and sorting. New music
  shows up by itself.
- **Playback:** with the screen off, from the lock screen, and with headset
  buttons. Pauses for calls and when headphones are unplugged.
- **Queue:** play next, add to queue, drag to reorder, shuffle and repeat. The
  queue and the place in the song are remembered.
- **Playlists:** create, reorder, and import or export M3U files. Songs in a
  playlist from a computer are matched with the files on the phone.
- **Lyrics:** from the file's tags or an `.lrc` file next to it. Lyrics with time
  stamps follow the song.
- **Equalizer:** ten bands, with the presets of the desktop app.
- **Sleep timer**, light and dark themes.

Not included: tag editing, a visualizer, ReplayGain, Android Auto and syncing
with the desktop.

## Formats

Android indexes and decodes the files, so the formats depend on the phone. MP3,
AAC, FLAC, Ogg Vorbis, Opus and WAV play on all phones. ALAC plays only on some.
WavPack and Monkey's Audio do not play.

## Privacy

Neutrino has no accounts, ads or tracking. It does not have Android's permission
to use the internet. Playlists and settings are left out of cloud backups; they
move only when you copy one phone directly to another.

Uninstalling the app deletes its playlists and settings, but not your music.
Export the playlists you want to keep first: open a playlist, then
**More options → Export M3U**.

## Requirements

Android 10 or newer.

## Building

You need JDK 21 and the Android SDK (platform 37). Point `ANDROID_HOME` or
`local.properties` to the SDK.

```bash
./gradlew testDebugUnitTest lintDebug   # tests and checks
./gradlew installDebug                  # for development
./gradlew assemblePreview               # the release build, signed for trying out
```

`core/` has the rules shared with the desktop app, without any Android code;
`data/` reads the phone's music and keeps playlists and settings; `playback/` is
the service that plays; `ui/` has the screens.

## License

[GPL-3.0-or-later](LICENSE) © 2026–2027 Vanguard Arts SRL. See
[NOTICE.md](NOTICE.md) for the libraries used.
