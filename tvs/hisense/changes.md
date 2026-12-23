# Hisense change log

| Date | Change | Reason | Result |
|---|---|---|---|
| 2026-10-31 | Backed up package lists to `backup-2026-10-31/` | Before first change | 140 packages, 16 third-party, 0 disabled |
| 2026-10-31 | Animation scales (window, transition, animator) 1.0 → 0.5 | Snappier UI | Applied. Undo: set back to 1.0 |
| 2026-10-31 | Private DNS: hostname `dns.adguard-dns.com` (was off) | Block ad/tracking domains | Applied. Undo: `settings put global private_dns_mode off` |
| 2026-10-31 | Batch 1: disabled `android.autoinstalls.config.google.gtvpai` | Pushes sponsored app installs | disabled-user |
| 2026-10-31 | Batch 1: disabled `com.hisense.storemode` | Retail store demo mode | disabled-user |
| 2026-10-31 | Batch 1: disabled `fusion.android.tv.demo` | RetailDisplay store demo | disabled-user |
| 2026-10-31 | Batch 1: disabled `com.google.android.feedback` | Feedback/crash reporting | disabled-user |
| 2026-10-31 | Batch 1: disabled `com.google.android.play.games` | Play Games, unused | disabled-user |
| 2026-10-31 | Batch 1: disabled `com.android.printspooler` | Printing, unused on TV | disabled-user |
| 2026-10-31 | Batch 1: disabled `com.google.android.apps.tv.dreamx` | Ambient Mode screensaver with recommendations | disabled-user |
| 2026-10-31 | Batch 2: disabled `com.mediatek.partner.airplay` | AirPlay, unused, always running | disabled-user |
| 2026-10-31 | Batch 2: disabled `com.mediatek.AirplayAPK` | AirPlay, unused | disabled-user; its AirPlay entry is gone from the Inputs pane (HDMI and tuner inputs unaffected) |
| 2026-10-31 | Batch 2: disabled `com.vt.tv.homekitproxy` | HomeKit bridge, unused, always running | disabled-user |
| 2026-10-31 | Batch 2: disabled `com.hisense.alexa` | Alexa, unused | disabled-user |
| 2026-10-31 | Batch 2: disabled `com.hisense.hibrowser` | Hisense browser, unused | disabled-user |
| 2026-10-31 | Batch 2: disabled `com.google.android.marvin.talkback` | TalkBack, unused | disabled-user |
| 2026-10-31 | Verification after batches 1 and 2 | User check | Works as before; home-screen ads still there; lag maybe slightly better (needs more use) |
| 2026-10-31 | Batch 3: disabled `com.google.android.videos` | Google TV movies/shop app; supplies the autoplay trailer previews on the home screen | disabled-user |
| 2026-10-31 | Verification after batch 3 | User check | Nothing broken; home-screen ads still there |
| 2026-10-31 | Installed Projectivy Launcher 4.72 (`com.spocky.projengmenu`, from Play Store, by user), enabled its accessibility service, `cmd package set-home-activity` to it | Ad-free replacement home screen | Installed |
| 2026-10-31 | Batch 4: disabled `com.google.android.apps.tv.launcherx` | Google TV home screen; serves the sponsored banner even in Apps-only mode | disabled-user. Boots into Projectivy. Home (adb-injected) goes to `setupwraith` RecoveryActivity for a few seconds, then Projectivy. Undo: `pm enable com.google.android.apps.tv.launcherx` |
| 2026-10-31 | Verification after batch 4 | User check | Projectivy works with a basic setup. Open: Inputs row sits at the top; wallpaper loads slowly |
| 2026-12-23 | Backed up package lists to `backup-2026-12-23/` | Before installing TV Home | 141 packages, 17 third-party, 15 disabled |
| 2026-12-23 | Installed TV Home (`io.github.lettuceketchup.tvhome`, own app, source in `tv-home/`) and copied its settings and wallpapers to `/sdcard/Android/media/io.github.lettuceketchup.tvhome/` | First test of the custom home screen | Works. Projectivy is still the home screen and its accessibility service is unchanged. Undo: uninstall TV Home from Settings > Apps (also removes its files) |
| 2026-12-23 | Verification of TV Home (over adb) | Test | Menus 0-7% late frames on a still, 0.4% over 1080p video, 4% over 4K60 video; 1080p video dropped 0 of 1,129 frames; memory about 53-63 MB (Projectivy 59 MB). Screensaver move was about 80% late, fixed with cached layers (2-3% after the first run). PC (HW4) and Airtel (HW5) open. Not tested: as the home screen, Home button, reboot, standby |
| 2026-12-23 | Updated TV Home (new wallpaper manager, settings row, Home and Back buttons) and sent its settings and wallpapers | User asked for the changes and the install | Works. PC and TV settings match |
| 2026-12-23 | Made TV Home the default home: `cmd package set-home-activity io.github.lettuceketchup.tvhome/.Home` | User asked for it as the default | Works. Projectivy stays installed as the fallback. Undo: `cmd package set-home-activity com.spocky.projengmenu/.ui.home.MainActivity` |
| 2026-12-23 | Turned off Projectivy's accessibility service and turned on TV Home's: `settings put secure enabled_accessibility_services io.github.lettuceketchup.tvhome/io.github.lettuceketchup.tvhome.HomeFix` | Only one home app should react to Google's recovery screen; the user asked to turn Projectivy's off | Works. Undo: same command with `com.spocky.projengmenu/com.spocky.projengmenu.services.ProjectivyAccessibilityService` |
| 2026-12-23 | Verification (over adb), with a restart | Test | Starts in TV Home, Wi-Fi on. Home from Settings returns to TV Home; Home again moves the cursor to the first app, then starts the screensaver. Home menus 1% late frames, manager 0-1% when moving; opening it or a small menu has about 6 late frames. Not tested: the real remote, waking from standby |
| 2026-12-23 | Observation: Wi-Fi was found off | TV log: asleep by timeout at 20:14, "Set WiFi disabled" at 20:17:28 with the screen off; what asked for it is not in the log | User turned it back on. Not caused by a button press: the last ones from adb were at 20:01. Watch for a repeat after standby |
| 2026-12-23 | Updated TV Home (`adb install -r`): videos drawn as app graphics; Choose mode in the wallpaper manager | User saw a blink and yellow colours when a video wallpaper started, and asked for a way to keep a long list tidy | User says Seashore looks better. Choose tested over adb. My tests replaced the TV's wallpaper settings for short times and put them back; the first one undid a Shuffle change the user had made on the TV, since restored |
| 2026-12-23 | Replaced 9 of the 13 still wallpapers with moving versions recorded from Wallpaper Engine (1080p, 60 fps), through the PC page | User asked for the stills to move as they do on the PC | Sent; about 1.9 GB free. 4k by vinci v, Country Stroll, Into The Woods and Rain drew only 14-32 frames a second on the PC and stay stills. The old stills can be made again with `scene_picture` in `manage.py` |
| 2026-12-23 | Updated TV Home (`adb install -r`): the screensaver clock stays still | It moved a little every minute, only for looks (the panel is an LCD); the user took it for a possible bug and asked to stop it | Installed; TV Home opens. The still clock was not watched for a full minute. The accessibility setting (Home button fix) was found empty right after; turned TV Home's service on again |
