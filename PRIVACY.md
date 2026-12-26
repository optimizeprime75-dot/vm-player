# VM Player — Privacy Policy

Last updated: 2026-12-26 (v3.1)

VM Player (Video Music Player) is an offline-first media player. It does
not collect, transmit, sell, or share any personal data.

## What the app does not do

- No accounts, no sign-up, no login.
- No analytics, no tracking, no advertising, no ad SDKs.
- No data is sent to the developer or to any third party. The app has no
  server of its own.

## Network use (only when you ask for it)

The internet permission is used only for actions you start yourself:

- Playing an online link/stream you paste or open (HTTP/HTTPS/HLS/RTSP/
  SMB/FTP and similar).
- Browsing or downloading from a network location you add (SMB/FTP/DLNA)
  or a direct link you choose to download.
- Casting to a Chromecast/DLNA device on your own Wi-Fi network, and
  discovering those devices.
- Checking for app updates: the app asks GitHub
  (api.github.com/repos/optimizeprime75-dot/vm-player) whether a newer
  release exists, and downloads the update APK from GitHub if you choose
  to install it. This happens when you tap Check for updates, and —
  unless you turn it off in Settings — at most once a day when the app
  starts. No personal data is sent; GitHub sees only the request itself,
  like any web request.

Nothing is uploaded. If a network link you save contains a password, it is
stored only in the app's private storage on your phone.

## Permissions and why

| Permission | Why |
|---|---|
| Read media video / audio (and storage on Android 12 and below) | List and play the videos and songs on your phone |
| Internet / network state / Wi-Fi state / Wi-Fi multicast | Online streams, network shares, downloads, finding cast/DLNA devices on your Wi-Fi |
| Foreground service (media playback / data sync) | Keep music, background audio, and downloads running with a notification |
| Post notifications | Playback and download controls in the notification shade |
| Wake lock | Keep playback from being interrupted by sleep |
| Modify audio settings | Volume and equalizer control |
| Install packages (request) | Install a downloaded VM Player update; Android still asks you to allow it for this app first |

## Data stored on your device

Playlists, favorites, playback history/resume positions, bookmarks,
settings, saved network locations, and crash logs are stored only on your
phone, inside the app. A crash log leaves the phone only if you choose
Settings → Report a problem and share it yourself. Uninstalling the app
removes this data. Backup/export files are created only when you ask, and
go where you choose to save or share them.

## Children

The app contains no ads, no purchases, and no user-generated content feed.
It plays media already on the device or links the user provides.

## Contact

Questions: open an issue in this repository.
