# Zinema

A home film site and Android app for the media servers of a local network (h5ai file lists). It finds the titles and posters by itself, keeps the list up to date, and plays them. It holds no films, and it only works for people who can already reach those servers.

## Android app

Get the newest APK from [Releases](https://github.com/chirodurdom-svg/zinema/releases/latest):

- `Zinema-<version>.apk` for phones and most TVs
- `Zinema-<version>-old-devices.apk` when the first one does not install

The app needs no computer. It talks to the media servers itself, plays every format as it is, downloads for watching without internet, and looks here for its own updates.

## Website

Needs [Node.js](https://nodejs.org) 20 or newer and [ffmpeg](https://ffmpeg.org).

    node server.mjs

Then open http://localhost:4600. `config.json` holds the servers, the port, and whether other devices in the house may connect (`"lan": true`). On Windows, `host-kit/SETUP.bat` sets up a whole PC.

## Changing the app and publishing updates

Double-click `PUBLISH.bat`. It builds, signs and uploads a new version; see [AGENTS.md](AGENTS.md).

## Building the app by hand

JDK 17 and the Android SDK (platform 36):

    cd android
    gradlew.bat :app:assembleRelease

Signing needs `android/porda.jks` and `android/keystore.properties` (`password=...`) of your own. `gradle :app:testDebugUnitTest` checks the library against the servers and writes the starting list into the app.

## Uses

[libVLC for Android](https://code.videolan.org/videolan/vlc-android) (LGPL 2.1 or later) plays the video.
