# Saurabh Music 2.0

A clean, isolated second Android app module. The original `:app` module remains intact and keeps its existing application ID and user data.

## First milestone
- Native Kotlin Android Views with a monochrome interface.
- Local audio library via MediaStore, queried on a worker thread.
- Search by track title or artist.
- Media3 ExoPlayer playback in a MediaSessionService.
- System media notification and lock-screen controls supplied by Media3.

## Build
`gradle --no-daemon :app-v2:assembleDebug`

The debug APK is generated at `app-v2/build/outputs/apk/debug/app-v2-debug.apk`.

## Package
`com.saurabh.musicplayer.v2` — installs alongside the original app.

This is the foundation release. Equalizer, playlists, lyrics, artwork browsing, and additional player controls are follow-up milestones, not claimed as implemented yet.
