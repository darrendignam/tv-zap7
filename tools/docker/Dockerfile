# The Android toolchain in an image, so building needs only Docker on the host.
# Adapted from github.com/Gathin23/cleanyourtv tools/docker/Dockerfile; its MIT license is in LICENSE.cleanyourtv.
# Temurin 17 is what Android Gradle Plugin 8 is tested against. The base is pinned by digest (17-jdk, 2026-12-03).
FROM eclipse-temurin:17-jdk@sha256:0a05b81b23c4695bbf6bfcd057feb642db27709891e77b97eedfd564800b4ffe

ARG CMDLINE_TOOLS_VERSION=11076708
# The SHA-256 Google publishes for that zip on developer.android.com/studio; a new version needs its own.
ARG CMDLINE_TOOLS_SHA256=2d2d50857e4eb553af5a6dc3ad507a17adf43d115264b1afc116f95c92e5e258
ARG COMPILE_SDK=34
ARG BUILD_TOOLS=34.0.0

ENV ANDROID_HOME=/opt/android-sdk \
    ANDROID_SDK_ROOT=/opt/android-sdk \
    GRADLE_USER_HOME=/gradle \
    DEBIAN_FRONTEND=noninteractive

RUN apt-get update \
    && apt-get install -y --no-install-recommends unzip curl make git \
    && rm -rf /var/lib/apt/lists/*

# sdkmanager only runs from cmdline-tools/latest, and the zip unpacks to cmdline-tools/.
RUN mkdir -p "$ANDROID_HOME/cmdline-tools" \
    && curl -fsSL -o /tmp/cmdline-tools.zip \
    "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip" \
    && echo "${CMDLINE_TOOLS_SHA256}  /tmp/cmdline-tools.zip" | sha256sum -c - \
    && unzip -q /tmp/cmdline-tools.zip -d "$ANDROID_HOME/cmdline-tools" \
    && mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest" \
    && rm /tmp/cmdline-tools.zip

ENV PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"

RUN yes | sdkmanager --licenses > /dev/null \
    && sdkmanager --install \
    "platform-tools" \
    "platforms;android-${COMPILE_SDK}" \
    "build-tools;${BUILD_TOOLS}" \
    && sdkmanager --list_installed

# Builds run as the caller's uid, so the Gradle volume and the SDK must be usable by any user.
RUN mkdir -p /gradle && chmod 777 /gradle
RUN find "$ANDROID_HOME" -type d -exec chmod a+rx {} + \
    && find "$ANDROID_HOME" -type f -exec chmod a+r {} + \
    && find "$ANDROID_HOME" -type f -perm /111 -exec chmod a+x {} +

# Without a passwd entry HOME is "/", where the Android Gradle Plugin cannot create .android.
ENV HOME=/gradle \
    ANDROID_USER_HOME=/gradle/.android

WORKDIR /workspace
