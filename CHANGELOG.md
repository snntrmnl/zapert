# Changelog

## 1.0.0

First release.

- nfqws2 v1.0.7 (zapret2, bol-van) with all 24 strategies of zapret-discord-youtube 2.0.0 (Flowseal).
- One tap on/off, Quick Settings tile (long press opens the app), autostart after boot.
- "zapert is on" notification with a Stop button, can be turned off in settings.
- YouTube WS (Flowseal's googlevideo window-size trick) as a switch.
- Own domain list, nfqws2 log, packets counter.
- Runs from `/data/adb/zapert` outside the app: closing the app does not stop the bypass;
  a watchdog restarts nfqws2 if it dies.
- Light and dark theme, optional Material You, English and Russian.
- arm64 and ARMv7 phones, Android 10+, root (KernelSU, Magisk, APatch).
- Works next to a VPN app: traffic inside the VPN tunnel is left alone.
