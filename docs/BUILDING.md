# Building and installing

There are three ways to build. All produce the same APK at `app/build/outputs/apk/release/app-release.apk`.

| Way | You need | Good for |
|---|---|---|
| Docker (`tools/build.sh`) | Docker only | No Android tooling on the machine |
| Gradle (`./gradlew`) | JDK 17 and the Android SDK | Repeated builds, CI |
| Android Studio | A recent Android Studio | Changing the code |

## Docker

```sh
git clone <this repository's URL> tv-zap7
cd tv-zap7
tools/build.sh
```

The first run builds the `zap7-android-build` image: Temurin JDK 17, Android SDK platform 34 and build-tools 34.0.0, several hundred MB. Every run after that takes about a minute. By default it runs the unit tests, lint, and the release build:

```sh
tools/build.sh                            # testReleaseUnitTest lintRelease assembleRelease
tools/build.sh assembleRelease            # just the APK
tools/build.sh testReleaseUnitTest        # just the tests
```

Settings, as environment variables:

| Variable | Default | Meaning |
|---|---|---|
| `IMAGE` | `zap7-android-build` | Docker image to build and run |
| `GRADLE_VOLUME` | `zap7-gradle` | Named volume holding the Gradle cache and the debug signing key |

Notes:

- **Keep the volume.** It holds the debug key that signs your APKs unless you set [your own](#signing). Deleting it makes the next APK refuse to install over the old one (see Troubleshooting).
- **Signing variables** (`ZAP7_KEYSTORE` and the others under [Signing](#signing)) are passed into the container, with the keystore mounted read-only.
- **Apple Silicon** runs the amd64 image under emulation. It works, but slowly.
- **Windows:** run the script in WSL 2 with Docker Desktop, or use Android Studio.

## Gradle

Install JDK 17 and the Android SDK with `platforms;android-34` and `build-tools;34.0.0`. Point `ANDROID_HOME` at the SDK, or write `sdk.dir=/path/to/sdk` into `local.properties`. Then:

```sh
./gradlew testReleaseUnitTest lintRelease assembleRelease
```

On Windows, use `gradlew.bat`.

## Android Studio

Open the folder, let Gradle sync, and use *Build > Generate App Bundles or APKs > Generate APKs*, or run the `app` configuration on a connected TV. The project uses Android Gradle Plugin 8.7.3 and Kotlin 2.0.21, so use an Android Studio version that supports AGP 8.7.

## Tests and reports

- Unit tests run on the JVM, with no device needed. They use trimmed real Init7 responses in `app/src/test/resources/fixtures`.
- Test report: `app/build/reports/tests/testReleaseUnitTest/index.html`
- Lint report: `app/build/reports/lint-results-release.html`

## Signing

Without a key set, the release build is signed with the debug key of the machine that builds it. That is fine for sideloading your own builds. The APKs on the Releases page are signed with the project's release key, so a downloaded APK and your own build do not install over each other.

To sign with your own key, create a keystore once, outside the repository:

```sh
keytool -genkeypair -keystore ~/keys/zap7.p12 -alias zap7 -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Zap7"
```

Then set these environment variables before building with Gradle or `tools/build.sh`:

| Variable | Meaning |
|---|---|
| `ZAP7_KEYSTORE` | Path to the keystore |
| `ZAP7_KEYSTORE_PASSWORD` | The keystore's password |
| `ZAP7_KEY_ALIAS` | The key's alias, `zap7` above |
| `ZAP7_KEY_PASSWORD` | The key's password, only if it differs from the keystore's (possible in old JKS keystores) |

Back up the keystore and its password. An update signed with another key does not install over the old app.

## Releasing

`.github/workflows/release.yml` runs when a tag starting with `v` is pushed. It checks the Gradle wrapper and that the tag matches `versionName`, runs the tests and lint, builds and signs the APK, verifies the signature, and publishes a GitHub release with the APK, its SHA-256, and the signing certificate's SHA-256.

Once per repository, store the key as Actions secrets, in *Settings > Secrets and variables > Actions* or with the GitHub CLI:

```sh
base64 -w0 ~/keys/zap7.p12 | gh secret set ZAP7_KEYSTORE_BASE64    # macOS: base64 -i ~/keys/zap7.p12
gh secret set ZAP7_KEYSTORE_PASSWORD                               # prompts for the value
```

The workflow expects the alias `zap7`. For each release:

1. In `app/build.gradle.kts`, raise `versionCode` by one and set `versionName`, for example to `0.2.0`.
2. Commit, tag and push:

   ```sh
   git commit -am "chore: release 0.2.0"
   git tag v0.2.0
   git push origin main v0.2.0
   ```

3. Follow the run under *Actions*. When it succeeds, the release is under *Releases*.

## Installing on the TV

1. Enable developer options. In *Settings > Device Preferences > About* (on Google TV: *Settings > System > About*), select *Build* seven times.
2. In *Developer options*, turn on *USB debugging*. Some TVs also have *Network debugging* or *ADB over network*.
3. From the computer:

   ```sh
   adb connect <tv-ip>:5555        # accept the prompt on the TV the first time
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

Zap7 appears in the TV's app list. To start it from the computer:

```sh
adb shell am start -n tv.zap7/.MainActivity
```

When you are done, turn USB and network debugging off again: an open ADB port gives anyone on the network full control of the TV.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | The installed copy was signed with another key. Run `adb uninstall tv.zap7` (this deletes favourites and settings), then install again. |
| "This connection is not an Init7 line" | The TV7 API grants access by IP address. The TV must reach the internet through the Init7 line, not over a VPN or mobile hotspot. |
| "No multicast data yet" | The router does not forward multicast. Check with `tools/probe/probe.sh 233.50.230.80` and see [Other TVs](OTHER-TVS.md#network). |
| Black picture on SRF channels, sound plays | The TV has no HEVC decoder for the Full HD feeds. Turn *Full HD for SRG channels* off in the menu. |
| No sound on some channels | The TV lacks a decoder for that channel's audio (MP2 or AC-3). See [Other TVs](OTHER-TVS.md#codecs). |
| Picture stutters on multicast | Datagrams are being dropped. Use Ethernet, and check the router's IGMP snooping. |

To see what the player is doing:

```sh
adb logcat | grep -E "zap7|ExoPlayer|MediaCodec"
```

## Regenerating the artwork and fonts

`art/make_art.py` draws the launcher banner (320x180), ZAP7 on a red 16-segment LED display, and the icon (96x96), a line-art TV with rabbit-ear antennas and ZAP7 on its screen. The 7 lights the same segments as the Z except the bottom ones. It draws polygons, so it needs only Python 3 with Pillow:

```sh
python3 art/make_art.py app/src/main/res
```

`art/make_font.py` turns the same display into two fonts for the guide's top row, the clocks and the menu logo: `font/zap7_led.ttf` with the lit segments, and `font/zap7_led_ghost.ttf` with every segment, which `ui/LedText.kt` draws dimly beneath. It also needs fontTools (`pip install fonttools`):

```sh
python3 art/make_font.py app/src/main/res
```
