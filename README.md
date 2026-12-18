# zapert

English · [Русский](README.ru.md)

An app that gets YouTube and Discord working again on a rooted Android phone. No VPN, no modules, no
reboots: install it, press the button, done.

Under the hood it runs [nfqws2](https://github.com/bol-van/zapret2) by bol-van with the strategies from
[zapret-discord-youtube](https://github.com/Flowseal/zapret-discord-youtube) by Flowseal, the same ones many
people use on Windows. zapert puts all of it behind one button. The bypass itself is their work; zapert
just installs it on the phone and runs it.

The app code was written with AI assistance. The idea, the testing and the decisions about what the app
should be are mine.

## What you need

- Android 10 or later, arm64 or ARMv7 (almost any phone from the last few years).
- Root via KernelSU, Magisk or APatch.
- A kernel with NFQUEUE and connbytes. Standard GKI kernels have both, so usually there is nothing to do.

## Getting started

1. Download the APK from [Releases](../../releases) and install it.
2. Open the app and allow root when your root manager asks.
3. Press the big button on the home screen.

If a site still does not load, open the Strategies tab and tap "Find a working strategy": the app tries every
option and tells you which ones work on your network. For YouTube you can also turn on YouTube WS in
Settings.

## What it does

- Turns on with one tap, from a Quick Settings tile, or by itself when the phone boots.
- All 24 Flowseal strategies, switchable without stopping the bypass. Which one is best depends on your
  ISP, so you mark the ones that work and the app remembers them.
- Picks a strategy for you: finds what is blocked on your connection, tries each strategy in turn and
  shows the results. The YouTube video stream and QUIC cannot be checked this way, so confirm the result
  by watching a couple of videos.
- Updates strategies: checks for a new Flowseal release, or takes a release zip or an unpacked folder
  (Settings → Flowseal strategies). If the new strategies need a different nfqws2, the app says so and
  keeps what you have.
- Your own list of sites, if you need to unblock something else. Changes apply right away, no restart.
- A notification with a Stop button. You can turn it off: the bypass keeps running without the app in
  memory.
- nfqws2 log, packet counter, light and dark theme, wallpaper colors (Material You), English and Russian.

## If something is wrong

- **A site does not open.** Try "Find a working strategy" or switch a few strategies by hand. ISPs block in
  different ways, there is no single strategy that works everywhere.
- **YouTube stutters.** Turn on YouTube WS in Settings. After a strategy change the player sometimes needs
  to reconnect: restart the video.
- **You found a bug, or the app does not work on your phone.** Open an [issue](../../issues) with the
  phone model, Android version, root manager and the log from the Log tab. It helps a lot.

## How it works

For those curious about what happens under the hood.

1. On first launch and after updates the app copies nfqws2, Lua scripts, domain lists, strategies and
   `zapert.sh` from `assets/zapret` to `/data/adb/zapert`, through a staging directory with verification.
2. `zapert.sh start <strategy>` starts a watchdog process that runs nfqws2, then adds iptables/ip6tables
   rules to the `mangle` table (queue 201, chains `zapert_out` / `zapert_in`). The rules are appended
   after the system's own mangle rules. If any rule fails, the start is rolled back.
3. Only the first packets of each connection on the YouTube/Discord ports are queued. With YouTube WS on,
   all outgoing TCP 443 packets are queued, because the window correction has to touch every packet.
4. Traffic inside a VPN tunnel (`tun*`) is skipped, so zapert can stay on next to a VPN app.
5. The watchdog and nfqws2 are moved out of the app's cgroup: closing the app does not stop the bypass.
   The watchdog restarts nfqws2 if it exits, at most 5 times in 5 minutes.
6. All control commands go through a single root shell and a single queue in the app (app, tile, boot job
   and notification cannot interleave), and through a lock in the script.

Only the phone's own traffic is processed (`OUTPUT`/`INPUT`); tethered clients are not affected.

## Known limitations

- YouTube WS changes the TCP window scale negotiated with googlevideo. If nfqws2 is restarted (strategy
  change, crash), connections opened before the restart lose the correction and may slow down until the
  player reconnects.
- The YouTube app mostly uses QUIC. YouTube WS only affects TCP.

## Strategies

The 24 `general*.bat` files from zapret-discord-youtube 2.0.0 are converted by
[`tools/convert_strategies.py`](tools/convert_strategies.py): WinDivert options (`--wf-*`) are dropped,
Game Filter profiles are disabled, YouTube WS uses the `ws-disorder` mode. Each strategy file holds one
nfqws2 argument per line; `@LUA@`, `@LISTS@` and `@BIN@` are replaced with paths on the phone. The
converter validates the whole set before replacing any file.

The app does the same conversion on the phone when a pack is imported or downloaded
(`core/PackConverter.kt`, checked against the Python converter by `PackConverterTest`). To update the
bundled set from a newer Flowseal pack:

```
python tools/convert_strategies.py "<zapret-discord-youtube folder>" app/src/main/assets/zapret/strategies
```

The nfqws2 version must match the pack's Lua scripts (`NFQWS2_COMPAT_VER`). Current: nfqws2 **v1.0.7**
from the zapret2 release, `binaries/android-arm64/nfqws2` (assets `bin/nfqws2`), sha256
`9eb655ece579569741cf6514fcef4b71838660b0f346b4a43c04cbde2bfca280`, and `binaries/android-arm/nfqws2`
(assets `bin/nfqws2-arm`), sha256 `9134edecfec1f405298680a67e49c03dadc3c9a25026438de55888426863befa`.

## Building

```
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. The project also opens in Android Studio.

`assembleRelease` signs with the key from `keystore.properties` next to `settings.gradle.kts`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). The file and the key are not in git. Without
it the release APK is unsigned.

## Code layout

- `core/Root`: one persistent su shell with a deadline per command.
- `core/Zapret`: root operations (install files, start, stop, status, domain list, reload).
- `core/Controller`: the only place that changes state; one queue for the app, tile, boot job and
  notification.
- `core/`: also strategies, settings, theme and language, tile, notification, autostart
  (`BootReceiver` → `AutostartJob`).
- `MainViewModel`: UI state. `ui/`: the interface ([docs/DESIGN.md](docs/DESIGN.md)).
- `assets/zapret/zapert.sh`: everything that runs on the phone as root.

## License

[MIT](LICENSE). nfqws2 (bol-van) and the Flowseal strategies and scripts are MIT as well. The nfqws2
binaries statically link LuaJIT (MIT), libmnl (LGPL-2.1) and libnfnetlink / libnetfilter_queue (GPL-2.0);
see [licenses/](licenses/). All license texts are also shown in the app under About.
