# Product

## Platform

android (`dev.jellyfinauto.app`)

## Users

- **Parked driver:** waiting or charging; browses and watches media from their own Jellyfin server on the car screen.
- **Passenger:** browses and controls playback from the car screen or the phone remote.
- **Driver in motion:** listens to audio/podcasts/movies with quick glanceable controls (play/pause, skip, steering wheel buttons), optional audio-only cover, and Waze/Google Maps turn-by-turn overlay.

## Product Purpose

Bring a self-hosted Jellyfin server to Android Auto with full account/library support, a phone remote control, and car-safe gestures & navigation overlays.

## Operating Context

- Car screens from 7" (800x480, low DPI) up to widescreen OEM displays; 7" is the legibility and touch-target floor.
- Android Auto draws templates, action strips, and media cards; Jellyfin Auto controls the `NavigationTemplate` surface (`WebView` + overlay Views).
- Parallel controls: steering wheel keys, Android Auto media card, phone remote bar, voice search (`MEDIA_PLAY_FROM_SEARCH`).

## Architecture Highlights

- **WebView + Navigation surface**: renders the user's Jellyfin web client directly onto the car display via `VirtualDisplay` + `Presentation`.
- **REST API companion**: `JellyfinApi.kt` powers the Android Auto media browser (`Continue Watching`, `Next Up`, `Latest`, `Favorites`, `Libraries`), `ThumbProvider` artwork, dynamic car **Go to** library list, and voice search.
- **Shared auth**: credentials entered in Jellyfin's web login (including Quick Connect / SSO) are synced from `localStorage` (`jellyfin_credentials`) into `SharedPreferences`.
