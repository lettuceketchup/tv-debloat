# TV Home

A small home screen for the Hisense, modelled on the user's Projectivy setup (screenshotted 2026-12-23): wallpaper left clear on top, a dark pill with Wi-Fi, Settings, clock and date at the top right, and in the lower part the inputs and one row of apps, with the top of the next row showing below it. The cursor starts on the first app and the inputs are one Up away; they disappear from the second row of apps down. Everything without the cursor fades a little, other rows more. It replaces Projectivy, where custom wallpapers need premium. Built on the approach of `../../redmi/hdmi-home/`: plain Android, no libraries.

## Buttons

- **Below the last app row** are one-press wallpaper settings: next wallpaper, moving wallpapers on/off, shuffle on/off, start the screensaver, and the wallpaper manager. The icons show the state.
- **Back** starts the screensaver. **Home** puts the cursor on the first app, or starts the screensaver if it's already there.

## Wallpapers and screensaver

**On the TV**, the manager sets the timing, order, animation, moving or still, and the screensaver. OK on a picture shows or hides it, and holding OK puts it on screen; the rotation goes on from there. Choose turns on a mode where OK ticks pictures on and off and Back ends it, moving the shown ones to the top and the hidden ones to the bottom. Reorder turns on a mode where OK picks a picture up, the arrows move it, OK drops it and Back ends. The order counts when Shuffle is off. Adding and removing pictures is done on the PC.

**On the PC:**

Open **TV Wallpapers** from the Start menu (`add-to-start-menu.ps1` puts it there; run it again if this folder moves), or run `python manage.py` (needs Pillow). It is a small server on this PC only, shown in a Chrome or Edge window of its own. It stops by itself once no window has been open for 10 minutes and nothing is converting. It has four tabs:

1. **Choose** lists the Wallpaper Engine catalog, newest first. Mark each Moving, Still or Hide (kept in `choices.json`); hidden ones only show under Hidden, so what is left under Not decided is what you haven't looked at, including anything installed later. Convert gets the wanted ones ready and doesn't touch the TV: Moving ones become videos (about 20 seconds each for recorded ones, 5-7 for video files), Still ones a 1080p picture of how they look on the PC (a few seconds). A Moving one in which nothing changes for 20 seconds is saved as a still. What fails stays wanted.
2. **Import to the TV** lists what is converted, with a tick each. Pointing at one plays it. Make it a still drops its video at once; Make it move sends it back to Choose. Import adds the ticked ones to the end of the TV's list and sends them, if 400 MB stay free there. A still that is already there keeps its place and starts moving.
3. **On the TV** reorders, hides, stops (Still) and removes, or adds any picture file (a photo needs no converting: it is only scaled to 1080p if it is bigger). It says when something here isn't on the TV yet; Send changes to the TV sends it. A removed wallpaper goes back to the converted ones, so putting it back needs no new conversion.
4. **Settings** has the timing, order, animation, clock and screensaver.

Convert, Import and Send open the **Progress** pane on the right: one line per wallpaper with its state and, at the end, its result or why it failed. Each press is one run; the last 20 are kept, folded, in `runs.json`. The Progress button shows or hides the pane.

Converted wallpapers that are not on the TV are in `converted/` (`<Wallpaper Engine id>.mp4`, not for stills, `.jpg`, `.json`, git-ignored). They stay after the original is unsubscribed; delete its files to forget one. `sent.json` is what the TV last had.

The two work together: the page brings in what was changed on the TV when it opens and before it sends (`python manage.py pull` does it by hand). It compares both sides with `sent.json` on the TV, the settings they last agreed on. If the same setting was changed on both, the PC's wins. `python manage.py test` checks this.

`films.py` makes the moving ones: H.264, 1080p (the most the app can show), up to 60 frames a second and 20 seconds, about 2-30 MB. Measured on the TV while the menus moved: 0% late frames at 30, 0.9% at 60. The pixel format must be yuv420p: the TV's decoder fails on 4:4:4, which ffmpeg's cross-fade gives unless told otherwise. Video wallpapers are converted from their file. Scenes and web wallpapers are drawn live by Wallpaper Engine, so they are played in a window on the PC and recorded. The window opens off the screen, where it draws just as fast. For that Wallpaper Engine is restarted with a 60 fps limit, no pausing and the RTX 3060 (Windows' graphics preference for it), and restarted again with its old settings. It is closed with `WM_CLOSE` to its `WPEEventWindow`: if it is killed, it opens its window with a Safe Start warning the next time and shows no wallpaper until OK is pressed. Those are kept in `engine-settings.json` until then; if a recording is interrupted, the page puts them back the next time it starts. On the built-in graphics heavy scenes drew only 14-32 frames a second, and two at once 17 each; on the RTX 3060 all of them draw 60, also two at once. That is the limit: it draws about 115 frames a second of heavy scenes in all, so four at once got 28 each and six 15. Converting beside a recording also slows it (to 36-50), so two record, then both convert, then the next two start. The PC's screen must be on, which the script sees to: while it is off, Windows draws only about 4 frames a second. One that still plays under 52 frames a second is tried once more alone, and then left out and stays wanted. Added pictures are copies in `files/wallpapers/`, which is git-ignored; removing one never touches Wallpaper Engine's files. `python manage.py check` tries every scene and lists the ones that don't give a picture.

The screensaver only runs on the home screen. It keeps the screen on while it shows, so the TV's 10-minute screen timeout doesn't end it. Any key except volume ends it, and that press does nothing else.

## Change the rest

1. Edit `files/config.json`, and put any images next to it in `files/`.
2. Press Send to TV on the page, or run `python manage.py push <hisense-ip>:5555`. The TV picks it up the next time the home screen shows.

| Key | Meaning |
|---|---|
| `wallpaper` | Set on the page or the TV: `pictures` (`file`, optional `video`, `still`, `hidden`), `moving` (false shows videos as stills), `minutes`, `order` (`shuffle` or `list`), `animation` (`fade`, `slide`, `zoom`, `none`), `seconds` |
| `screensaver` | Set on the page: `minutes` (0 = off), `background` (`black` or `wallpaper`), `clock` (`side`, `split`, `under`, `light`, `bold`, `serif`, `stacked`), `position` (`left`, `center`, `right`) |
| `status` | Set on the page: top-right clock and date, `side` (default), `below`, `line`, `bare` or `inline` |
| `dim` | Darkens the whole wallpaper, 0-100 (default 0; the bottom always has a soft shade) |
| `columns` | Apps per row, 4-9 (default 7). Fewer means bigger tiles |
| `otherRowsOpacity` | How visible the rows without the cursor are, 0-100 (default 45). The inputs fade less |
| `sameRowOpacity` | The same for the other items in the row with the cursor (default 80) |
| `apps` | Order of the app grid. `id` is the package; optional `name` and `icon` (16:9 image, e.g. 640x360). Installed apps not listed come after, by name |
| `hide` | Packages to leave out |
| `inputs` | `id`, `name`, optional small square `icon`, optional `background` image. The box is as wide as the name needs, and the image is cropped from its centre to fit, so use a wide one (e.g. 480x136) with nothing important at the edges. HDMI 1/2/3 are `.../HW4`, `HW5`, `HW6` |

A missing or broken config shows all apps and HDMI 1-3. `manage.py` checks the file for typos before sending.

## Build

`./build.sh` in Git Bash runs the check (`test/OrderTest.java`) and writes `tvhome.apk`.

## How it works

- Videos play in a `TextureView`. In a `SurfaceView` this TV blanks the screen, loads its own picture settings and changes the colours (Seashore turned yellow).
- `Home.java` is the screen, `Manager.java` the wallpaper manager, `Store.java` reads and saves `config.json`, `Ticker.java` is the clock with rolling digits, `Order.java` the app order, and `HomeFix.java` an accessibility service.
- **Why the service:** with Google's launcher disabled, `com.google.android.tungsten.setupwraith/.RecoveryActivity` has a higher Home priority than any installed launcher, so the Home button lands there first. It normally closes itself at once and Android returns to the last home app, so TV Home has to be started as one (`-a android.intent.action.MAIN -c android.intent.category.HOME`; a plain `am start -n` leaves Projectivy in that place). `Home.java` sees such a Home press only as a very short pause. The service opens TV Home when the TV starts, or if the recovery screen stays. It reads no screen content and filters no keys.
- **Why `Android/media/<package>`:** Android 11 refuses adb writes to `Android/data`.

## Switch to it, and back

Log each step in `../changes.md`. Projectivy stays installed as the fallback.

- To TV Home: `cmd package set-home-activity io.github.lettuceketchup.tvhome/.Home`, and `settings put secure enabled_accessibility_services io.github.lettuceketchup.tvhome/io.github.lettuceketchup.tvhome.HomeFix`
- Back to Projectivy: `cmd package set-home-activity com.spocky.projengmenu/.ui.home.MainActivity`, and `settings put secure enabled_accessibility_services com.spocky.projengmenu/com.spocky.projengmenu.services.ProjectivyAccessibilityService`

Only one of the two services should be on, or both react to the recovery screen.
