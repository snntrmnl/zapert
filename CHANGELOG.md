# Changelog

## 1.1.0

Redesigned the interface.

## 1.0.0

First release.

- nfqws2 v1.0.7 (zapret2, bol-van) with all 24 strategies of zapret-discord-youtube 2.0.0 (Flowseal).
- Strategy updates: check GitHub for a new Flowseal release, or import a release zip or an unpacked
  folder. The pack is converted on the phone, checked for compatibility with the bundled nfqws2 and for
  missing files, and can be reverted to the bundled one. Domain lists are kept.
- Strategy test: checks which endpoints are blocked without the bypass, then tries every strategy
  against them and offers to mark the working ones. Runs in a short foreground service, so the app can
  be minimized; can be stopped at any time.
- One-tap toggle, Quick Settings tile (long press opens the app), start on boot.
- Status notification with a Stop action, can be turned off.
- YouTube WS (Flowseal's TCP window trick for googlevideo) as an option.
- Custom domain list, applied without restarting nfqws2. nfqws2 log, packet counter.
- Runs from `/data/adb/zapert` outside the app: closing the app does not stop the bypass;
  a watchdog restarts nfqws2 if it exits.
- Works next to a VPN app: traffic inside the VPN tunnel is skipped.
- Light and dark theme, optional Material You, English and Russian.
- arm64 and ARMv7, Android 10+, root (KernelSU, Magisk, APatch).
