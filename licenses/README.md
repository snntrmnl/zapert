# Third-party components

| Component | Author | License | Where in this repo |
|---|---|---|---|
| [zapret2](https://github.com/bol-van/zapret2) v1.0.7: `nfqws2` binaries (android-arm64, android-arm), lua library | bol-van | MIT, [zapret2-LICENSE.txt](zapret2-LICENSE.txt) | `app/src/main/assets/zapret/bin/nfqws2*`, `app/src/main/assets/zapret/lua/zapret-*.lua` |
| Libraries statically linked into `nfqws2`: LuaJIT (OpenResty), libmnl, libnfnetlink, libnetfilter_queue | Mike Pall / OpenResty, netfilter.org | MIT, LGPL-2.1+, GPL-2.0+, [nfqws2-libraries-LICENSES.txt](nfqws2-libraries-LICENSES.txt); source: [zapret2 v1.0.7](https://github.com/bol-van/zapret2/tree/v1.0.7) and zapert's GitHub releases | inside `app/src/main/assets/zapret/bin/nfqws2*` |
| [zapret-discord-youtube](https://github.com/Flowseal/zapret-discord-youtube) 2.0.0: strategies (converted), lua scripts, fake payload blobs, domain lists | Flowseal (includes bol-van's work) | MIT, [zapret-discord-youtube-LICENSE.txt](zapret-discord-youtube-LICENSE.txt) | `app/src/main/assets/zapret/{strategies,lua,bin/*.bin,lists}` |

The Windows parts of these projects (winws2, WinDivert) are not included.
The same license texts are bundled in the APK (`assets/licenses`) and shown in the app.
