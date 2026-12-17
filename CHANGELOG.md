# Changelog

All notable changes to MemePocket are documented here. Versions follow the
GitHub Release tags (`v<versionName>`), which is also what the in-app OTA
updater compares against.

## [1.0.0] — 2026-12-17

First release. Made by Zayn Stark.

### Added
- Private meme vault (app storage, never the gallery by default) with
  masonry grid, search, All/Reddit/Facebook/Favorites filters, source tags,
  favorites, long-press multi-select share/delete, and a detail view with
  share, clipboard copy, favorite and move-to-trash.
- Drag-select crop over a frozen screen with adjustable corners and a
  Copy / Share / Save / Cancel toolbar.
- Floating preview card after each clip (Share / Delete / Open) with a
  configurable auto-dismiss time.
- Trash with restore, delete forever, clear-all confirmation, and
  configurable auto-clear (default 30 days), purged on launch and boot.
- Five triggers, several at once: floating bubble foreground service
  (tap/long-press/drag, notification actions, restarts after boot),
  default-assistant gesture, Quick Settings tile, double Volume Down, and
  Volume Up + Down together.
- Two capture engines with automatic fallback: accessibility
  `takeScreenshot` (Android 11+) when the service is alive, otherwise a
  MediaProjection session — so capture keeps working when an OEM battery
  manager kills accessibility.
- Capture Health screen: live status for accessibility, overlay, battery,
  notifications, assistant role and bubble, deep links to the exact system
  settings pages, "Fix now", and "Test capture".
- Settings: auto-copy, optional gallery copy, floating preview, preview
  seconds, PNG/JPG format, trash auto-clear days.
- In-app OTA updates from GitHub Releases (daily auto-check + manual),
  signed with a stable key so updates install over previous versions.
- Adaptive launcher icon (smiling pocket) with monochrome variant, and a
  sticker-scrapbook UI in cream, ink, sunny yellow, coral and teal.
