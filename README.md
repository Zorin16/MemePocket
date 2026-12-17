# MemePocket 👛✂️

[![Build](https://github.com/Zorin16/MemePocket/actions/workflows/build.yml/badge.svg)](https://github.com/Zorin16/MemePocket/actions/workflows/build.yml)
[![Latest release](https://img.shields.io/github/v/release/Zorin16/MemePocket)](https://github.com/Zorin16/MemePocket/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0%2B-green.svg)](#requirements)

**Clip memes from Reddit, Facebook, or anywhere — straight into a private
pocket, never your gallery.**

You're scrolling, a meme appears, you want to send it to a friend. The old
way: screenshot → it lands in your gallery → share → remember to delete it
later → gallery slowly fills with junk. MemePocket removes every step after
"share":

1. **Trigger** MemePocket without leaving the app you're browsing.
2. **Drag** a rectangle over just the meme on the frozen screen.
3. The crop is **copied to your clipboard** and **saved inside MemePocket**
   (private storage, not the gallery), and a floating card lets you
   **Share** (WhatsApp etc.), **Delete**, or **Open** it instantly.

Made by **Zayn Stark**.

## Features

- **Private vault** — memes live in the app's own storage like notes, with
  search, source tags (Reddit / Facebook / …), favorites, filters and
  multi-select share/delete. Your gallery stays clean.
- **Drag-select crop** — frozen screen, dimmed outside the selection,
  draggable corners, Copy / Share / Save / Cancel toolbar.
- **Floating preview** — thumbnail + Share / Delete / Open right after a
  clip, auto-dismissing after a time you choose.
- **Trash that behaves** — restore, delete forever, clear all, and
  auto-clear after a configurable number of days (default 30).
- **Your rules** — auto-copy on/off, optional gallery copy (off by default),
  PNG/JPG, preview duration, trash retention.
- **In-app OTA updates** — MemePocket checks GitHub Releases daily and can
  download + install updates itself. Your pocket survives every update.
- **Sticker-scrapbook design** — cream paper, ink outlines, sunny yellow,
  coral and teal. Handcrafted, not generic.

## Triggers

Several can be on at once; pick what fits your phone and habits.

| Trigger | How | Needs accessibility? | Survives restart? |
|---|---|---|---|
| Floating bubble | Tap the ✂ bubble (long-press opens the app, drag to move) | No | Restarts itself if it was on |
| Default assistant | Long-press home / assistant gesture | No | Yes — the role is remembered |
| Smart Button (vivo) | Physical Smart/AI button, set to "Google Assistant" with MemePocket as default assistant | No | Yes — the role is remembered |
| Quick Settings tile | "Clip meme" tile in the shade | No | Yes |
| Double Volume Down | Press Vol− twice quickly | Yes | Only while the service stays on |
| Volume Up + Down | Press both volume keys together | Yes | Only while the service stays on |

> **Why so many?** On many phones (vivo especially) the battery manager
> turns accessibility services off after a while or after a restart, and no
> normal app can switch accessibility back on by itself — that's Android
> security. So MemePocket treats accessibility as an optional booster
> (instant screenshots + volume shortcut + source tagging), never as the
> only path. The bubble, assistant gesture and QS tile keep working with
> accessibility completely off, using Android's MediaProjection screen
> capture instead. The built-in **Capture Health** screen shows exactly
> what's live, what died, and opens the exact system page to fix it —
> no silent failures.

Note: Volume + Power is Android's own screenshot shortcut and cannot be
reassigned by any app, so MemePocket doesn't pretend to offer it. Making
MemePocket the default assistant replaces Google Assistant for the assistant
gesture; that's your choice, explained in the app before you enable it.

**vivo Smart Button:** the physical Smart/AI button only offers
"Google Assistant / Google Search / None" — apps can't claim it directly.
But on most vivo builds, choosing "Google Assistant" routes to your
*default* assistant, so with MemePocket in that role the Smart Button
clips memes. Shortcuts → **Smart Button (vivo) → Set up** walks through it
step by step. If your build still opens Google directly, it bypasses the
default assistant and the bubble/volume triggers are the way to go — the
app says so honestly instead of promising magic.

Since v1.1.0 the whole app is animated, too: tab slides, detail pop,
card press feedback, bubble pop-in, preview slide — short and tasteful,
sticker-scrapbook style kept.

## UI concepts

These boards are the design concepts the app was built from:

| Capture flow | Home vault |
|---|---|
| ![Capture flow concept](docs/images/board-1-capture-flow.webp) | ![Home vault concept](docs/images/board-2-home-vault.webp) |

| Detail, edit & trash | Shortcuts, health & settings |
|---|---|
| ![Detail and trash concept](docs/images/board-3-detail-trash.webp) | ![Shortcuts and health concept](docs/images/board-4-shortcuts-health.webp) |

## Permissions, honestly

| Permission | Why |
|---|---|
| Display over other apps | The floating bubble, selection overlay and floating preview |
| Accessibility (optional) | Instant screenshots, volume-key shortcut, tagging which app you captured from. It does **not** read screen content, messages, or typing — the service config doesn't even request window content |
| Screen capture (MediaProjection) | Fallback capture engine when accessibility is off. Android asks once per session; a notification shows while the session is ready and can stop it |
| Notifications | The capture-ready foreground notification, and warnings if capture stops working |
| Battery unrestricted (optional) | Stops OEM battery managers from killing the bubble in the background |
| Install packages | Only for OTA updates you tap to install |
| Internet | Only to check/download OTA updates from GitHub |
| Storage (old Android only) | Only if you turn on "also save to gallery" on Android 9 and below |

MemePocket has no accounts, no analytics, no ads, and no server. Your memes
never leave your phone unless you share them.

## Setup tips

- If the Accessibility toggle is greyed out (sideloaded apps on Android 13+):
  **App info → ⋮ → Allow restricted settings**, then enable
  "MemePocket capture".
- On vivo: set MemePocket's battery to **Unrestricted**, allow
  **Auto-start**, and lock it in Recents so the bubble survives.
- Image clipboard paste depends on the receiving app/keyboard; if an app
  won't paste images, use the floating **Share** button — that always works.

## Requirements

- Android 8.0 (API 26) or newer
- Instant accessibility screenshots need Android 11+; older versions use the
  MediaProjection path automatically

## Building

The APK is built by GitHub Actions on every push
([workflow](.github/workflows/build.yml)) and published to
[Releases](https://github.com/Zorin16/MemePocket/releases) as
`MemePocket-v<version>.apk`, which is also the OTA update source.

To build locally you need JDK 17 and the Android SDK (compileSdk 35):

```bash
gradle wrapper --gradle-version 8.9   # repo ships wrapper properties only
./gradlew assembleDebug
```

Release builds are signed with the long-lived key in
`keystore/memepocket-release.p12` (password + alias live in Actions secrets,
never in the repo) so OTA updates install over previous versions. Without
the secrets, CI falls back to a debug APK.

Tech: Kotlin, Jetpack Compose (Material 3), AGP 8.5.2, Kotlin 2.0.20,
Gradle 8.9, OkHttp for the updater. No other runtime dependencies.

## License

[MIT](LICENSE) © Zayn Stark
