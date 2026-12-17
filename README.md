<p align="center"><img src="docs/readme-header.png" alt="Zap7: a red LED display reading ZAP7 inside an old TV with rabbit-ear antennas" width="640"></p>

# Zap7 for Android TV

Zap7 is an unofficial Android TV player for [Init7](https://www.init7.net)'s TV7 IPTV service. It is fast to zap and quiet to look at, and the remote does what you expect. It is not affiliated with or endorsed by Init7. TV7 is Init7's name for its service.

| | |
|---|---|
| ![Info banner with now, next and stream badges](docs/screenshots/banner.png) | ![Channel list with what is on now](docs/screenshots/channel-list.png) |
| ![Guide grid with the video playing on in the corner](docs/screenshots/guide.png) | ![Menu with audio, subtitles and settings](docs/screenshots/menu.png) |

Zap7 works only on an Init7 internet connection: the TV7 API grants access by the connection's IP address, and the app checks this when it starts.

## Features

- **Channels:** the full TV7 lineup, about 240 channels, numbered in Init7's order. Zap with CH+/CH-, Up/Down, or the number keys.
- **Streams:** HLS by default. Multicast (UDP) is used for channels that have no HLS stream, or for every channel when *Prefer multicast* is on.
- **Full HD:** the SRG channels' 1080p50 HEVC feeds are used where available. This can be turned off in the menu.
- **Info banner:** now and next, a progress bar, and stream badges (resolution, codec, transport). Info expands it to the programme description.
- **Channel list:** all channels or favourites, with what is on now. Hold OK on a channel to add or remove a favourite.
- **Guide:** a grid of channels and the next six hours, 90 minutes on screen at a time, with the focused programme's episode, genre, age rating, description and credits where the guide provides them. The channel playing carries on in the bottom right corner while you browse, and OK tries another channel there before you go full screen. Channels come in fixed pages of a screenful: the grid never scrolls, and CH+/CH- turn a whole page with the focus on the same line.
- **Favourites:** the channel list, the guide and CH+/CH- show all channels or only the favourites. Switch in the list (Left/Right), on the guide's tabs (Up from the top row, then Left/Right) or in the menu (*Channels*).
- **Audio and subtitles:** choose the audio track and subtitles (DVB subtitles and closed captions). Audio description tracks are skipped unless chosen.
- **Recovery:** retries with backoff and detects stalls. A status line says what is wrong, for example when the router does not pass multicast.
- **Caching:** the lineup is cached for 6 hours and the guide is refreshed every 3 hours. Logos are cached on disk.

## Remote

| Key | Action |
|---|---|
| Up / Down, CH+ / CH- | Previous or next channel |
| 0-9 | Channel number |
| OK | Channel list (CH+ / CH- zap with the list open, hold OK on a channel to add or remove a favourite; Left/Right switch between All and Favourites) |
| Left, Guide | Guide (arrows move through the grid, CH+ pages up and CH- down (the menu can swap them), 0-9 jump to a channel, OK plays the channel in the corner and OK again goes full screen, hold OK adds or removes a favourite; Up from the top row reaches the All / Favourites tabs) |
| Right, Menu | Menu: audio, subtitles, favourite, all channels or favourites, settings, stream details |
| Info | Expanded banner with programme details |
| Last channel, Audio track, Captions | The same actions, where the remote has these keys |
| Back | Close what is open |

## Install

Turn on developer options and network debugging on the TV (see [Installing on the TV](docs/BUILDING.md#installing-on-the-tv)), and install `adb` on a computer.

**Download:** the [latest release](../../releases/latest) has a signed APK, built from the tagged source by GitHub Actions.

```sh
adb connect <tv-ip>:5555
adb install -r tv-zap7-<version>.apk
```

**Build from source:** you need Docker.

```sh
tools/build.sh                                            # test, lint and build
adb connect <tv-ip>:5555
adb install -r app/build/outputs/apk/release/app-release.apk
```

Zap7 then appears in the TV's app list. Your own build and the release are signed with different keys, so to switch between them run `adb uninstall tv.zap7` first. That deletes favourites and settings.

- [docs/BUILDING.md](docs/BUILDING.md) covers building with Docker, Gradle or Android Studio, signing, releasing, installing and troubleshooting.
- [docs/OTHER-TVS.md](docs/OTHER-TVS.md) covers what to check and change for other TVs: network and multicast, codecs, remote keys, screen, tuning, language, and other IPTV providers.

## Requirements

- Android TV or Google TV running Android 8.0 (API 26) or newer.
- An Init7 connection.
- **For multicast channels**, a router with IGMP proxy enabled (WAN upstream, LAN downstream). About 140 channels are multicast-only. Check with `tools/probe/probe.sh 233.50.230.80`.
- **For Full HD**, a hardware HEVC decoder.

It has been tested on a Sony Android TV, with HLS, Full HD, AC-3 and MP2 audio.

## Code

- `data/` handles the Init7 API client, M3U parsing, the lineup merge (M3U order, API HLS links, Full HD lists), guide parsing and the on-disk cache.
- `playback/` covers stream choice, the Media3 ExoPlayer setup, the multicast data source, recovery, status text and track labels.
- `ui/` holds the panels (channel list, guide, menu, banner), adapters, channel navigation, time formats, and the LED text of the guide's top row, the clocks and the menu logo.
- `tools/` contains the Docker build and the multicast probe.
- `.github/workflows/release.yml` builds, signs and publishes the APK for each version tag.

Kotlin, plain Views and AndroidX Media3, with no Leanback library. JVM unit tests in `app/src/test` run against trimmed real API responses.

## Credits

- The feature set is modelled on [init7-tv-webos](https://github.com/ArdaDaMarda/init7-tv-webos), a TV7 app for LG webOS. No code is shared.
- Playback uses [AndroidX Media3](https://github.com/androidx/media) (Apache License 2.0).
- `tools/docker/Dockerfile` is adapted from [cleanyourtv](https://github.com/Gathin23/cleanyourtv) (MIT License, see `tools/docker/LICENSE.cleanyourtv`).
- The screenshots show channel logos and broadcast frames from the channels' live programmes.

## License

[MIT](LICENSE)
