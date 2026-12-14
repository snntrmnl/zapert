# zapert

English · [Русский](README.ru.md)

DPI bypass for rooted Android phones. zapert runs [nfqws2](https://github.com/bol-van/zapret2) by bol-van
with the strategies from [zapret-discord-youtube](https://github.com/Flowseal/zapret-discord-youtube) by
Flowseal. No VPN, no Magisk/KernelSU module, no reboot. The bypass itself is their work; zapert installs
and controls it.

The app code was written with AI assistance (Claude).

## Requirements

- Android 10 or later, arm64 or ARMv7. The matching nfqws2 build is selected automatically.
- Root: KernelSU, Magisk or APatch. The app uses `su`.
- A kernel with NFQUEUE and connbytes support (standard GKI kernels have both).

## Tested on

So far zapert has been tested on one phone: OPPO Find X8 Ultra (Snapdragon 8 Elite, arm64), ColorOS 17
(Android 17), GKI kernel 6.6, KernelSU 3.3.0, Russian mobile network.

Magisk, APatch, Android 10–16 and ARMv7 phones are supported by the code but have not been tested yet.
If it works (or does not) on your device, please open an issue with the phone model, Android version,
root manager and the log from the Log tab.

## Installation

Download the APK from [Releases](../../releases), install it, grant root access in your root manager and
turn the bypass on. If a site still does not load, try other strategies; for YouTube also try the
YouTube WS option in Settings.

## Features

- One-tap toggle, Quick Settings tile, start on boot.
- All 24 Flowseal strategies, switchable while running. There is no built-in recommendation: what works
  depends on the network, so you mark working strategies yourself.
- Strategy test: finds which endpoints are blocked without the bypass, tries every strategy against
  them (HTTPS, 8 s per endpoint, throttled connections count as blocked) and offers to mark the working
  ones. QUIC and the YouTube video stream itself are not tested.
- Strategy updates: check GitHub for a new Flowseal release, or import a release zip or an unpacked
  folder (Settings → Flowseal strategies). Packs that need a different nfqws2 are rejected.
- Custom domain list. Changes are applied without restarting nfqws2; app updates do not touch it.
- YouTube WS (Flowseal's TCP window trick for googlevideo) as a separate option, off by default.
- Status notification with a Stop action (can be turned off). It is a regular notification, not a
  foreground service: the bypass does not depend on the app process.
- nfqws2 log, packet counter, light and dark theme, optional Material You, English and Russian.

## How it works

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
