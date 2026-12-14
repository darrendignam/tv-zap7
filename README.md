# TV7 for Android TV

An unofficial Android TV player for [Init7](https://www.init7.net)'s TV7 IPTV service. It is not affiliated with or endorsed by Init7.

It works only on an Init7 internet connection. The TV7 API grants access by the connection's IP address, and the app checks this when it starts.

## Features

- **Channels:** the full TV7 lineup (about 240 channels), numbered in Init7's order.
- **Streams:** HLS by default. Multicast (UDP) is used for channels that have no HLS stream, or for every channel when *Prefer multicast* is on.
- **Full HD:** the SRG channels' 1080p50 feeds (HEVC, about 27 Mbit/s) are used where available. This can be turned off in the menu.
- **Info banner:** now and next, a progress bar, and stream badges (resolution, codec, transport).
- **Channel list:** all channels or favourites, with what is on now.
- **Guide:** six hours ahead, with programme details. Only optional fields the guide actually provides are shown.
- **Audio and subtitles:** choose the audio track and subtitles. Audio description tracks are skipped unless chosen.
- **Recovery:** retries with backoff (1, 2, 4, 8, then 15 s) and detects stalls. A status line says what is wrong, for example "no multicast data" when the router does not pass IGMP.
- **Caching:** the lineup is cached for 6 hours and the guide is refreshed every 3 hours. Logos are cached on disk.

## Remote

| Key | Action |
|---|---|
| Up / Down, CH+ / CH- | Previous or next channel |
| 0-9 | Channel number |
| OK | Channel list (hold OK on a channel to add or remove a favourite; Left/Right switch between All and Favourites) |
| Left, Guide | Guide |
| Right, Menu | Menu: audio, subtitles, favourite, settings, stream details |
| Info | Expanded banner with programme details |
| Last channel, Audio track, Captions | The same actions, where the remote has these keys |
| Back | Close what is open |

## Requirements

- Android TV or Google TV running Android 8.0 (API 26) or newer.
- An Init7 connection.
- **For multicast channels**, the router must forward multicast: enable its IGMP proxy, with WAN as upstream and LAN as downstream. A switch between the router and the TV needs IGMP snooping. A wired connection is recommended. About 140 channels are multicast-only.
- **For Full HD**, a hardware HEVC decoder. If the TV has none, turn *Full HD for SRG channels* off in the menu.

## Build

With Docker, so the host needs no JDK or Android SDK:

```sh
tools/build.sh
```

The first run builds the toolchain image. Every run tests, lints and builds `app/build/outputs/apk/release/app-release.apk`.

With a local JDK 17 and Android SDK 34, or from Android Studio:

```sh
./gradlew testReleaseUnitTest lintRelease assembleRelease
```

The release build is signed with the debug key of whoever builds it, which is fine for sideloading. If an installed copy was built on another machine, uninstall it before installing yours.

## Install

1. On the TV, enable *Developer options*, then *USB debugging* or *Network debugging*.
2. Install over the network:

   ```sh
   adb connect <tv-ip>:5555
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

TV7 then appears in the TV's app list.

## Checking multicast

To see whether multicast reaches the TV at all, run the probe:

```sh
tools/probe/probe.sh 233.50.230.80    # SRF 1; optional port and seconds follow
```

It joins the group from the TV over adb, just as the app does, and reports datagrams, Mbit/s and the MPEG-TS PIDs it saw. Zero datagrams means the network is not forwarding multicast, not that the app is at fault.

## Code

- `data/` handles the Init7 API client, M3U parsing, the lineup merge (M3U order, API HLS links, Full HD lists), guide parsing and the on-disk cache.
- `playback/` covers stream choice, the Media3 ExoPlayer setup, the multicast data source, recovery, status text and track labels.
- `ui/` holds the panels (channel list, guide, menu, banner), adapters, channel navigation and time formats.
- JVM unit tests in `app/src/test` run against trimmed real API responses in `app/src/test/resources/fixtures`.

## Credits

- The feature set is modelled on [init7-tv-webos](https://github.com/ArdaDaMarda/init7-tv-webos), a TV7 app for LG webOS. No code is shared.
- Playback uses [AndroidX Media3](https://github.com/androidx/media) (Apache License 2.0).
- `tools/docker/Dockerfile` is adapted from [cleanyourtv](https://github.com/Gathin23/cleanyourtv) (MIT License).
