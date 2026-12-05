# Lyric Wallpaper for Android

Shows the song playing in any music app (YouTube Music, Spotify, Apple Music, ...) with
time-synced lyrics. Two modes: a full-screen lyrics view, and a real live wallpaper.

Android companion to the macOS [Lyric Wallpaper](https://github.com/Adityamunna19/lyric-wallpaper).

## Features

- Works with any music app that shows a media notification
- Synced lyrics from [LRCLIB](https://lrclib.net), looked up automatically for each song
- Live wallpaper mode and full-screen lyrics mode
- Themes you can pick and customize in the app

## Build

1. Open this folder in Android Studio and let Gradle sync.
2. Build > Build Bundle(s) / APK(s) > **Build APK(s)**, or press Run with your phone plugged in
   (USB debugging on).
3. The APK is at `app/build/outputs/apk/debug/app-debug.apk`.

## First run on the phone

1. Open the app > **Set up** > allow notification access (needed to read what any music app is playing).
2. Play a song in any music app.
3. Tap **Full-screen lyrics**, or **Set as live wallpaper** and confirm.

## How it works

- `NowPlayingListener.kt` reads the current track and playback position from the media session.
- `Lyrics.kt` fetches synced lyrics from LRCLIB.
- `LyricWallpaperService.kt` and `LyricsActivity.kt` draw the lyrics with the HTML in `app/src/main/assets/`,
  connected through `WebBridge.kt`.

## Limitations

- Lyrics are timed line by line; the word highlight is estimated within each line.
- Not every song has synced lyrics on LRCLIB.
