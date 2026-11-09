# TV Debloat

Make two Android-based TVs fast and ad-free again by disabling the ads, sponsored rows, telemetry and preinstalled bloat over ADB from this PC, and swapping in a lightweight home screen where that helps.

Started 2026-10-31, during the October 2026 "debloat your smart TV with an AI agent" trend.

## Goals

1. **No home-screen ads.** No sponsored rows, autoplay trailers or promoted apps on the Google TV home, even in Apps-only mode.
2. **Less lag.** Fewer background services, more free RAM, snappier navigation and app launches.
3. **Keep what's used.** Streaming apps, the Jellyfin client, HDMI inputs (set-top box) and CEC, the Play Store, the remote and voice search must keep working.
4. **Fully reversible.** Disable instead of uninstall, back up the package list before touching anything, and log every change so it can be undone.
5. **Repeatable.** Keep a per-TV list of disabled packages that can be reapplied after a firmware update brings things back.

Out of scope: ads inside apps (YouTube's own player ads can't be removed by disabling system packages; DNS blocking only helps partly), rooting, and flashing custom firmware.

## Order of work

1. **Hisense Tornado 2.0.** Only lags a little and is available now, so it's the low-risk test bed.
2. **Haier.** Slower and laggier, so it gains more, but it's only available later. Reuse what was learned on the Hisense.

## Approaches to choose from

| # | Approach | What it does | Pros | Cons |
|---|---|---|---|---|
| A | **Agent-driven manual ADB** (the [tv-detox](https://github.com/ansub/tv-detox) style) | Claude Code connects over ADB, dumps this TV's real package list, and proposes what to disable. You approve each batch. | Fits the exact model and firmware; you see every change; easiest to undo | Slower; takes more judgement per package |
| B | **[CleanYourTV / tv-vibehack](https://github.com/Gathin23/tv-vibehack)** | Ready-made debloat lists plus a replacement launcher, run over Wi-Fi ADB | Largest community, has a tested-device table, includes a Python ADB client for TVs that block stock adb | Lists were written for other TVs; review them first; only removes system-level ads |
| C | **Launcher swap only** (Projectivy Launcher, FLauncher, or a repo launcher such as [Claude-TV](https://github.com/vishalsingh2972/Claude-TV) or [tv-home](https://github.com/mihirgupta0900/tv-home)) | Replaces the ad-filled home screen and leaves the system alone | Smallest change | Google TV's own home keeps running in the background unless disabled; Google TV gives its setup app Home-button priority |
| D | **Light-touch tweaks** ([Tellyscope](https://github.com/man15h/tellyscope) or plain adb) | Private DNS ad-blocking, shorter animations, cache clearing | Nearly zero risk; good first step | Doesn't remove the ad services |

**Chosen path (used on both TVs):** D first (quick and safe), then A with Projectivy Launcher from C. B's lists were read only as a reference for what's safe to disable.

## Files

- [DEVICES.md](DEVICES.md): the TVs, their software, the network, and the tools on this PC
- [CHECKLIST.md](CHECKLIST.md): prep, per-TV run and verification checklists
- [CLAUDE.md](CLAUDE.md): rules for Claude Code sessions in this folder
- `tvs/<tv>/`: one folder per TV
  - `backup-<date>/`: package lists saved before the first change
  - `changes.md`: every change made on the TV, with its reason, result and undo
  - `disabled.txt`: disabled packages, one per line, to reapply after a firmware update
  - Haier only: [reference.md](tvs/haier/reference.md) (the TV, its remote and its keys), `background-restricted.txt`, `bench/` results, `input-icons/` (Projectivy HDMI cards and the script that draws them), `quick-settings/` (screenshots and GIFs of the bar), `wallpapers/`
  - Hisense only: `package-notes.md`
  - Redmi only: `hdmi-home/` (source, `build.sh` and APK of the HDMI home app)
- [bench.sh](bench.sh): boot time, memory, app launch and home-screen jank benchmark over adb
- [tv-quick-settings/](tv-quick-settings/): submodule ([lettuceketchup/tv-quick-settings](https://github.com/lettuceketchup/tv-quick-settings)). The Haier has no quick menu outside Live TV, so this app adds one: a bar over any app, opened from the remote, with backlight, warmth, picture and sound modes, colour-key presets, screen off and a sleep timer. Clone with `git clone --recurse-submodules`, or run `git submodule update --init`.

## Status (2026-11-03)

- **Hisense:** done (tweaks, 15 packages disabled, Projectivy). See `tvs/hisense/`.
- **Haier:** debloat done and in daily use (4 batches, Projectivy, background restriction on 11 streaming apps). See `tvs/haier/changes.md`.
  - Projectivy is set up with a clock and date in the status bar and custom HDMI cards (HDMI 1 empty, 2 camera, 3 PS5 or PC, 4 Jio set-top box). The Bing "Photo of the Day" wallpaper plugin is installed, because Projectivy's Reddit source stays blurred on this network.
  - The tv-quick-settings release build is installed and in use. Projectivy's accessibility service is off, because it broke held volume; that also turned off Projectivy's button remapping.
- **Redmi (2026-11-09):** done and confirmed working. Used only to reach the Jio box on HDMI 1, so almost everything was removed: 27 packages disabled, HDMI-CEC on, stock launcher replaced by a 12 KB home app (`tvs/redmi/hdmi-home/`) that jumps to HDMI 1 after boot and standby wake, with a Jio/Settings menu on later Home presses. The remote's PatchWall button is caught by an accessibility service in the same app and acts as Home. A quick-settings bar was dropped: apps can't change this TV's picture settings (vendor `tvserver` is blocked; Xiaomi's API calls do nothing), and the bootloader is locked. PatchWall itself can't be disabled (firmware re-enables it). See `tvs/redmi/changes.md`.
- **Open on the Haier:**
  - In Projectivy, pick the new `hdmi1.png` and `hdmi3-ps5-pc.png` images for the HDMI 1 and HDMI 3 cards (the ports were mislabelled before 2026-11-03).
  - Test YouTube and Spotify casting. Spotify Connect may need `cmd appops set com.spotify.tv.android RUN_ANY_IN_BACKGROUND allow`.
  - Watch whether `com.haier.launcher.haiermatrix` (Haier TV+) re-enables itself again. Suspect: the Zeasn service `com.zeasn.deviceportal.asdprovider.haier8688.bluetooth`, left alone because it may update the remote.
  - Optional benchmark comparisons with `bench.sh`.
- When finished, turn off only **USB debugging**, not the Developer options switch, which may reset the 0.5 animation scales.

## Screenshots

### tv-quick-settings bar (emulator)

Recorded on the `haier_tv` emulator running the real build, so the backdrop is plain grey (the emulator has no Haier panel or video). On the TV the bar floats over whatever is playing.

![The bar opening, backlight up, then the Picture pane (emulator recording)](tvs/haier/quick-settings/bar-demo.gif)

| Bar open | Picture mode pane |
|---|---|
| ![Bar with Backlight, Warmth, Preset, Picture, Sound, Output and Sleep tiles](tvs/haier/quick-settings/bar-open.png) | ![Picture tile open with its mode list](tvs/haier/quick-settings/bar-picture-pane.png) |

Colour keys on the remote switch presets without opening the bar (Evening shown), and the sleep timer warns a minute before it turns the TV off.

![Pressing the colour keys: Night, Evening, Day, then picture off](tvs/haier/quick-settings/presets-demo.gif)

| Preset toast | Sleep warning |
|---|---|
| ![Evening preset toast: Backlight 60, Warm](tvs/haier/quick-settings/preset-toast.png) | ![Sleeping in 1 min, OK adds 10 min, Back dismisses](tvs/haier/quick-settings/sleep-warning.png) |

### Haier Projectivy HDMI cards

Drawn by [make_cards.py](tvs/haier/input-icons/make_cards.py) for the Projectivy home screen, one per port.

| HDMI 1 | HDMI 2 | HDMI 3 | HDMI 4 |
|---|---|---|---|
| <img src="tvs/haier/input-icons/hdmi1.png" width="220"> | <img src="tvs/haier/input-icons/hdmi2-camera.png" width="220"> | <img src="tvs/haier/input-icons/hdmi3-ps5-pc.png" width="220"> | <img src="tvs/haier/input-icons/hdmi4-jio.png" width="220"> |

The card styles compared before drawing them (mock):

<img src="tvs/haier/input-icons/styles-preview.png" width="600">

### Haier remote (HTR-U27E)

<table><tr>
<td><img src="tvs/haier/remote-htr-u27e.jpg" width="80"></td>
<td valign="top">Key codes and how presses arrive are in <a href="tvs/haier/reference.md">reference.md</a>.</td>
</tr></table>

## References

- [TechCrunch: People are using AI to make their smart TVs dumb again](https://techcrunch.com/2026/10/19/people-are-using-ai-to-make-their-smart-tvs-dumb-again/)
- [It's FOSS: People Are Using AI to Get Rid of Smart TV Ads](https://itsfoss.com/news/debloat-smart-tv/)
- [TechPP: How I Made My Android TV Faster and Ad-Free Using Claude Code](https://techpp.com/2026/10/18/speed-up-android-tv-claude-code/)
- Other repos: [android-tv-makeover](https://github.com/kulwantnagi/android-tv-makeover), [Glass TV](https://github.com/cocombee/glass-tv)
