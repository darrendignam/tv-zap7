# Running Zap7 on other TVs

Zap7 was built and tested on one TV: a **Sony Android TV**, wired to the router. Nothing in the code is specific to Sony. It uses standard Android TV APIs and AndroidX Media3, so it should run on any Android TV or Google TV with Android 8.0 or newer: TVs from Sony, Philips, TCL or Hisense, Chromecast with Google TV, Google TV Streamer, Nvidia Shield, and Fire TV with Fire OS 7 or newer (sideloaded).

What differs between devices is the network, the decoders, the remote, and the screen. This page covers each, with what to check and which code to change.

## Quick check on a new TV

1. Install and start the app (see [Building](BUILDING.md#installing-on-the-tv)).
2. **HLS:** channel 1 (SRF 1) should play within a few seconds. If it shows "not an Init7 line", the TV is not reaching the internet through Init7.
3. **Full HD:** SRF 1's banner should show `FULL HD · HEVC · HLS`. If the picture is black but sound plays, see [Codecs](#codecs).
4. **Audio formats:** open the menu (Right) on SRF 1, then on a regional channel such as Tele Bärn. Both should list an audio track, Dolby Digital on SRF and MPEG audio on Tele Bärn, and both should have sound.
5. **Multicast:** tune channel 17 (3+ SERIES, multicast-only). If it stays on "No multicast data yet", see [Network](#network).
6. **Remote:** try every key in the README's remote table. Keys the TV keeps for itself are covered under [Remote](#remote).

## Network

**HLS** (the default) is plain HTTPS. It works over Ethernet or Wi-Fi, as long as the TV's traffic leaves through the Init7 line. A VPN on the TV or the router breaks the access check.

**Multicast** needs three things:

1. **The router forwards multicast from Init7.** Enable its IGMP proxy, with WAN as upstream and LAN (and Wi-Fi, if wanted) as downstream. Without it, every multicast channel stays on "No multicast data yet".
2. **The LAN delivers it to the TV.** A switch between router and TV needs IGMP snooping, or multicast floods every port. Wi-Fi works only if the router sends multicast to Wi-Fi clients. Many routers convert it to unicast or rate-limit it, so prefer Ethernet: a Full HD feed is about 27 Mbit/s.
3. **The TV accepts it.** Some Wi-Fi drivers drop multicast unless an app holds a `WifiManager.MulticastLock`. Zap7 takes one whenever a multicast stream is open (`WifiMulticastLock` in `playback/MulticastDataSource.kt`). Over Ethernet the lock changes nothing.

`tools/probe/probe.sh <group>` tests steps 1 to 3 from the TV itself, without the app. The group is the address in the channel's `udp://@…` URL in Init7's M3U, for example `233.50.230.80` for SRF 1.

The socket asks for a 2 MB receive buffer (`RECEIVE_BUFFER_BYTES`), but the kernel caps it at twice `net.core.rmem_max`, which was 512 KB on the test TV. If multicast stutters on a slow TV, the buffer is a suspect. Raising `rmem_max` needs root, so Ethernet is the practical fix.

## Codecs

Zap7 lets the TV's own decoders do the work. The codecs seen so far, all on HLS:

| Channel | Video | Audio |
|---|---|---|
| SRF 1, Full HD feed | HEVC 1080p50 | AC-3 (Dolby Digital) |
| Tele Bärn (a regional Swiss channel) | H.264 | MP2 (MPEG-1 Layer II) |
| 3+ | | MP2 |

Other channels may use other codecs. The banner shows the video codec, and the menu shows the audio codec.

If a channel plays without picture or sound, the TV lacks that decoder, or misreports it:

- **No picture on SRG Full HD:** the TV has no HEVC decoder. Turn *Full HD for SRG channels* off in the menu. To make that the default, change `fullHd`'s default to `false` in `Settings.kt`.
- **Decoders that misreport their limits:** some TVs declare odd limits. MediaTek declares no channel count for its MP2 decoder, which Media3 then reports as "exceeds capabilities". The player still uses such decoders, and the menu lists those tracks (`trackChoices` in `MainActivity.kt`). Check logcat for `NoSupport` or `Format exceeds selected codec's capabilities` lines to see what a TV reports.
- **No sound on some channels:** the TV truly lacks an MP2 or AC-3 decoder. This is common on cheaper sticks, and AC-3 is often passthrough-only. The fix is software decoding with Media3's [FFmpeg decoder extension](https://github.com/androidx/media/tree/release/libraries/decoder_ffmpeg). It is not on Maven Central, so build it once with the Android NDK as its README describes. Add the AAR as a dependency, then turn it on in `playback/TvPlayer.kt`:

  ```kotlin
  DefaultRenderersFactory(context)
      .setEnableDecoderFallback(true)
      .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
  ```

  Check the license of the FFmpeg build you use. Depending on its configuration it is LGPL or GPL, which applies to APKs you distribute.

## Remote

Keys are handled in `MainActivity.kt`. `onKeyDown` routes keys to whichever overlay is open, and `watchingKey` handles them while watching. Every action has a D-pad route, so a minimal remote is enough:

| Action | Dedicated key | D-pad route |
|---|---|---|
| Guide | Guide | Left |
| Menu | Menu | Right |
| Channel list | | OK (released) |
| Zap | CH+ / CH- | Up / Down |
| Programme details | Info | |
| Audio track, subtitles | Audio, Captions | Menu |

Some TVs keep Guide, Info or Menu for their own UI, so the app never receives them. To map an extra key, find its key code. `adb shell getevent -l` shows the raw scan code, and `adb shell dumpsys input` names the key layout file that turns it into a `KEYCODE_…`. Then add a branch to `watchingKey`. `OK_KEYS` lists the keys treated as OK.

## Screen

- Layouts are in dp for Android TV's standard 960x540 dp screen. 720p and 1080p UIs look the same, and 4K TVs render the UI at 1080p.
- The overlays keep a margin from the screen edges: 48 dp in the banner, 24 to 40 dp in the guide, and 20 to 28 dp inside the list and menu panels. If your TV crops the edges (overscan), raise `paddingStart` and `paddingEnd` in `res/layout/banner.xml`, `channel_list.xml` and `menu_panel.xml`, and the `guide_margin_*` values in `res/values/dimens.xml`. The guide's margins and `guide_video_*` sizes also place the video in its corner.
- Colours are in `res/values/colors.xml`, and text styles in `res/values/themes.xml`.
- The app keeps the screen on while it is in front, so the TV's screensaver does not start during live TV.

## Tuning

| What | Where | Default |
|---|---|---|
| Buffer: minimum, maximum, before start, after a stall | `TvPlayer.kt` `MIN_BUFFER_MS`, `MAX_BUFFER_MS`, `START_BUFFER_MS`, `RESTART_BUFFER_MS` | 15 s, 30 s, 1 s, 2 s |
| How far behind live HLS plays | `TvPlayer.kt` `HLS_LIVE_OFFSET_MS` | 12 s |
| Retry backoff | `Recovery.kt` | 1, 2, 4, 8, then 15 s |
| Stall before reload | `Recovery.kt` `STALL_MS`; first multicast start `MULTICAST_FIRST_START_MS` | 12 s; 20 s |
| "No multicast data" hint; give up on a multicast feed | `Recovery.kt` `NO_DATA_HINT_MS`; `MulticastDataSource.kt` `NO_DATA_FAIL_MS` | 6 s; 20 s |
| Lineup and guide refresh, guide span | `Repository.kt` `LINEUP_MAX_AGE`, `GUIDE_MAX_AGE`, `GUIDE_WINDOW` | 6 h, 3 h, 6 h |
| Guide grid: time on screen, step | `GuideGrid.kt` `GuideTime.SPAN`, `GuideTime.SLOT` | 90 min, 30 min |
| Default settings | `Settings.kt` | HLS, Full HD on, subtitles off |

On a device with little memory, lower `MAX_BUFFER_MS` first.

## Language and time

- Times use the TV's time zone.
- UI text is English, and all of it is in `res/values/strings.xml`, day and month names included. To translate, copy that file to a `res/values-xx/` folder (for example `values-de`) and translate the values. Android then picks the file that matches the TV's language. Translate every string: `lintRelease` fails on a missing one.
- Programme titles and descriptions come from Init7's guide as they are.

## Other IPTV providers

Only the `data/` layer is Init7-specific: `Init7Api.kt` (endpoints and the access check) and `Lineup.kt` (merging Init7's M3U, channel API and Full HD lists). For another provider, produce the same `Channel` list and `Guide` from its M3U and EPG, for example XMLTV. `playback/` and `ui/` need no changes.
