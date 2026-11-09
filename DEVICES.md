# Devices and Tools

Fields marked **TBD** get filled in from the TV (Settings → System → About) or from `adb shell getprop` during the first session.

## TV 1: Hisense Tornado 2.0 (first target)

| Field | Value |
|---|---|
| Size | 55" |
| Exact model number | TBD (adb reports product songshan_emH, model "Smart TV"; check Settings → About) |
| OS / home screen | Google TV, **Apps-only mode on**. It still shows ads and slows down. |
| Android version / security patch | Android 11 (Google TV), patch 2025-06-01 |
| Firmware / build | 01.00.04.06 (`Hisense/songshan_emH/songshan:11/RTT2.220118.001/01.00.04.06`), MediaTek |
| RAM / storage | 1.75 GB RAM (~580 MB available at idle); /data 6.7 GB, 2.3 GB free |
| Current state | Lags a little; low risk, available now |
| IP address on Wi-Fi | `<hisense-ip>` (not reserved in the router yet) |
| Developer options / USB debugging | On. adb authorized over Wi-Fi (2026-10-31). |

## TV 2: Haier (later)

Reference for the TV and its remote (settings keys, key codes, quirks, adb tips): `tvs/haier/reference.md`.

| Field | Value |
|---|---|
| Size | 55" |
| Exact model number | TBD (adb reports product hanyang, model "haierATV"; check Settings → About) |
| OS / home screen | **Android TV (not Google TV)**: stock launcher `com.google.android.tvlauncher` is the home app. |
| Android version / security patch | Android 11, patch 2025-11-01 |
| Display | 4K panel, but Android draws at 1920×1080, 320 dpi (its only display mode, `dumpsys display`, 2026-11-02); video plays at 4K on a separate layer and the UI is upscaled 2× |
| Firmware / build | `Haier/hanyang/hanyang:11/RTO5.260324.001/15077437`, MediaTek/MStar m7322 |
| RAM / storage | 1.3 GB RAM (~460 MB available at idle); /data 4.2 GB, 1.1 GB free |
| Current state | **Very slow and laggy.** Should gain the most. Stock launcher alone uses ~197 MB. |
| IP address | `<haier-ip>` (not reserved; on a different network from the Hisense). Find it with a port-5555 scan. |
| Developer options / USB debugging | On. adb authorized over Wi-Fi (2026-11-02). |
| Remote | Haier HTR-U27E, Bluetooth (input device "HaierTV-RC"). Photo, buttons, key codes and how presses arrive: `tvs/haier/reference.md` |

## TV 3: Redmi (Xiaomi)

| Field | Value |
|---|---|
| Size | TBD |
| Exact model number | `MiTV-AXFR0` (brand Redmi, product/device `rango`) |
| OS / home screen | **Android TV**: stock launcher `com.google.android.tvlauncher` is the home app. Xiaomi PatchWall (`com.mitv.tvhome.atv`) is installed but not the home and not running. |
| Android version / security patch | Android 11 (API 30), patch 2024-05-05 |
| Display | 1280×720, 213 dpi |
| Firmware / build | `Redmi/rango/rango:11/RTT0.210630.002/1986`, Amlogic T5D (`ro.board.platform=t5d`), 32-bit ARM (armeabi-v7a), 4 cores |
| RAM / storage | **~1 GB RAM (~115 MB available 7 min after boot), swap 500 MB nearly full**; /data 4 GB, 1.3 GB used, 2.5 GB free |
| Current state | Old and cheap; worst of the three on RAM. Baseline taken 2026-11-09, 7 min after boot: MemAvailable 117 MB, load average 23 (post-boot `dex2oat`). |
| IP address | `192.168.29.214` (on the PC's Wi-Fi, not reserved in the router) |
| Developer options / USB debugging | On. adb authorized over Wi-Fi (2026-11-09). |
| Packages | 111 at start (108 system, 3 third-party: JioTV+, Hotstar, Xiaomi handbook); 27 disabled by 2026-11-09. Change log: `tvs/redmi/changes.md` |
| How it is used | Only to reach the Jio Hybrid STB on **HDMI 1** (CEC on, the box shows up as a CEC device). No streaming apps. Home is our own `io.github.lettuceketchup.hdmihome` (`tvs/redmi/hdmi-home/`): boots straight to HDMI 1; the PatchWall remote button (Android `BUTTON_5`) acts as Home. Bootloader locked, no root. |

## How the TVs are used

Applies to both TVs; note any differences per TV here.

- **Network:** Wi-Fi, same network as this PC, so ADB over Wi-Fi works
- **Streaming apps:** Hotstar, Prime Video, YouTube, YouTube Music, Netflix, SonyLIV, Zee5, JioCinema, Crunchyroll, Spotify and the other third-party apps (Hisense list in `tvs/hisense/backup-2026-10-31/`). Prime Video and YouTube Music confirmed in use; must keep.
- **Jellyfin client:** watches the Jellyfin server that runs on this PC
- **HDMI inputs:** a set-top box and/or other devices. Keep the input switcher, the TV tuner/source services and HDMI-CEC working.
  - Haier picture/sound settings are stored in `Settings.Global` (`picture_backlight`, `picture_blue_light`, `picture_mode`, `sound_style`, ...); writing `picture_backlight`, `picture_mode`, `sound_style`, `picture_color_temperature` or `power_picture_off` applies immediately; `picture_blue_light` does nothing visible (tested 2026-11-02, `tv-quick-settings/docs/haier-tests.md`). Dump in `tv-quick-settings/docs/haier-global-settings.txt`. The stock quick menu (Settings key) only works on HDMI/Live TV and only has picture mode.
  - Haier ports: HDMI 4 = Jio set-top box, HDMI 2 = camera, HDMI 3 = PS5 or PC (long cable, swapped as needed), HDMI 1 = not connected. Projectivy card images: `tvs/haier/input-icons/` (on the TV in `Pictures/InputIcons`).
  - Haier: the set-top box is a JioFiber box on HDMI. HDMI is shown through the MediaTek Live TV app (`com.mediatek.wwtv.tvcenter`), so usage stats count HDMI viewing as Live TV time. Keep it.
- Also check during setup: Chromecast / Google Cast, voice search on the remote, Bluetooth remote pairing

## This PC

| Field | Value |
|---|---|
| OS | Windows 11 Home (build 26200) |
| Shells | PowerShell 5.1, Git Bash |
| Claude Code | 2.1.310 |
| Python | 3.12 (`python`), 3.13 (`py`) |
| Node | 24.11 |
| Git | 2.51 |
| winget | 1.29 |
| **adb** | **Not installed yet.** See the checklist. |
| scrcpy | Not installed (optional: mirrors the TV screen to the PC, handy for screenshots) |
| Media server | Jellyfin and related apps run on this PC |
