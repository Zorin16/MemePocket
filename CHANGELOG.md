# Changelog

All notable changes to MemePocket are documented here. Versions follow the
GitHub Release tags (`v<versionName>`), which is also what the in-app OTA
updater compares against.

## [1.1.0] — 2026-12-17

First on-device feedback round (vivo). Made by Zayn Stark.

### Fixed
- System Back now walks back through the app — meme detail returns to the
  Pocket grid, multi-select cancels, Trash/Settings return to Pocket —
  instead of closing MemePocket.
- Floating bubble reliability: if the foreground-service start is refused
  (seen on vivo), MemePocket retries with a fallback start, restarts the
  bubble on launch/resume and after returning from permission settings,
  and Capture Health now shows the real reason plus a working **Start**
  button instead of a silent "Bubble is off".
- Detail metadata chips wrap onto multiple lines instead of running off
  the right edge; long source-app labels on grid cards ellipsize cleanly.

### Added
- **Smart Button (vivo) trigger guide** in Shortcuts: make MemePocket the
  default assistant, point the Smart Button press action at "Google
  Assistant", and the physical button clips memes on builds that route to
  the default assistant. Assist/voice-command invocations now start a
  capture directly. The guide is honest about builds that bypass the
  default assistant.
- **Animations everywhere:** direction-aware tab slides, detail pop
  open/close, card fade/scale-in with press feedback, bottom-nav bounce,
  animated health pill/status colors, selection toolbar slide-up with
  popping corner handles, floating preview slide/fade, and a bubble
  pop-in with tap pulse. All short (200–350 ms), nothing looping.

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
