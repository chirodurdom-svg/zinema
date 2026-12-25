# Zinema

An Android app and a home website for watching films and series from the media servers of a local network (h5ai file lists and Emby). It finds titles, posters, seasons and episodes by itself, keeps the list up to date, and plays every file as it is.

The same pages also come as an app for Windows 10 and 11.

Zinema holds no films. It only works for people whose network can already reach those servers.

**[Download the newest version](https://github.com/chirodurdom-svg/zinema/releases/latest)** · [What changed](CHANGELOG.md)

## Installing the app

1. Open the [newest release](https://github.com/chirodurdom-svg/zinema/releases/latest) on the phone.
2. Download `Zinema-<version>.apk`. If it does not install, take `Zinema-<version>-old-devices.apk`, for older phones and some TVs.
3. Android asks whether this source may install apps. Allow it.
4. Open Zinema on the Wi-Fi of the house.

Android 7 or newer. No account, no computer needed. Install new versions over the old one: history and downloads stay. From 1.5 on the app finds updates itself, in **Settings, App, Check for updates**.

**On a PC:** download `Zinema-<version>.exe` and open it. Windows may say it does not know the publisher: choose **More info**, **Run anyway**. It finds updates itself too.

## What the app does

**Finding something**
- Home page with a banner, Trending, Recently uploaded and a row for every section
- Bottom bar: Home, Movies, Series, Animation, Genre, Downloads
- Search while you type, across everything or inside the open section, with help for small spelling mistakes
- Filter by year, quality, dual audio and more; suggestions from what you watched; search by voice
- Other servers: add an Emby server you may use (Jellyfin should work too, but is not tried yet), and change between them in **Settings, App**
- Rating, story and cast from [TMDB](https://www.themoviedb.org). This product uses the TMDB API but is not endorsed or certified by TMDB.
- Looks for new uploads when it opens, and every 10 minutes while it is open

**Player**
- Plays MKV, MP4, AVI, H.264, HEVC and surround sound without converting anything
- Audio language, subtitles, subtitle size, colour, position, background and timing, audio sync, speed
- Screen sizes: Best fit, Fit screen, Fill, 16:9, Center
- Lock, mute, next episode, episode list, sleep timer, Picture-in-Picture, background play
- Clean voice (voices up, music down), volume above 100%, your own subtitle files, pictures on the seek bar
- Goes on where you stopped

| Shortcut | What it does |
|---|---|
| Slide up or down on the left | Brightness |
| Slide up or down on the right | Volume |
| Slide sideways | Seek |
| Double-tap left or right | Back or forward 10 seconds |
| Press and hold | Double speed (off at first, turn it on in Settings) |

Every shortcut and every button can be switched off in **Settings, Player**.

**Downloads**
- Up to five downloads at the same time, with pause and resume; deleting has Undo, then removes the file for good
- Kept on the phone, on a memory card or in a folder of your own
- Smart download: while you watch a downloaded episode, the next one comes by itself (off at first)
- Whole seasons with one button, at night if you like, and new episodes by themselves
- Wi-Fi only, unless you allow mobile data

**Yours**
- Profiles for the family, each with avatar or photo, name, theme, history and watchlist
- Kids profile with a PIN, app lock with your fingerprint
- A notification when a series on your watchlist has new episodes
- Backup in one file. All of it stays on the phone.

**If the app closes by itself**, the next start shows a report with the reason. Send it to whoever looks after the app.

## The website

The same pages for a browser, run by one computer in the house. It needs [Node.js](https://nodejs.org) 20 or newer and [ffmpeg](https://ffmpeg.org), which converts what a browser cannot play.

    node server.mjs

Then open http://localhost:4600. `config.json` holds the servers, the port and whether other devices in the house may connect (`"lan": true`). There is no password, so keep it inside your own network. `host-kit/SETUP.bat` sets up a whole Windows PC.

## Changing the app and publishing updates

Double-click `PUBLISH.bat`. It takes the next version number, builds, signs, and puts the code and the APKs here; phones find the update by themselves. `COPY-TO-PENDRIVE.bat` takes the project to another PC. [AGENTS.md](AGENTS.md) explains the project to developers and AI assistants.

By hand, with JDK 17 and the Android SDK (platform 36):

    cd android
    gradlew.bat :app:assembleRelease

Signing needs `android/porda.jks` and `android/keystore.properties` (`password=...`) of your own; they are not in this repository.

## Uses

[libVLC for Android](https://code.videolan.org/videolan/vlc-android) (LGPL 2.1 or later) plays the video.
