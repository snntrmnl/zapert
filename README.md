# zapert

Android-приложение для обхода блокировок DPI (YouTube, Discord и сайты из списков) на телефоне с root,
без VPN и без модулей. Внутри [nfqws2](https://github.com/bol-van/zapret2) от bol-van и стратегии из пака
[zapret-discord-youtube](https://github.com/Flowseal/zapret-discord-youtube) от Flowseal.
Обход блокировок — их работа, zapert только запускает её на телефоне.

Код приложения написан с помощью ИИ (Claude).

## Что нужно

- Android 10+, процессор arm64 или ARMv7 (32-бит): nfqws2 под процессор приложение выбирает само.
- Root (KernelSU, Magisk или APatch). Приложение просит root через `su`.
- Ядро с NFQUEUE и connbytes (обычные GKI-ядра подходят).

Zygisk не нужен. Перезагрузка не нужна.

## Что умеет

- Включение одним касанием, плитка в шторке, автозапуск после загрузки.
- Все 24 стратегии Flowseal, переключение на лету. Встроенной «рекомендованной» нет: какая работает,
  зависит от оператора, рабочие отмечаешь звёздочкой сам.
- Свои сайты в отдельном списке, обновления приложения его не трогают.
- YouTube WS (приём Flowseal для googlevideo) — отдельным переключателем, по умолчанию выключен.
- Журнал nfqws2, светлая и тёмная тема, Material You, русский и английский.

## Как работает

1. При первом запуске и после обновления приложение копирует из `assets/zapret` в `/data/adb/zapert`
   nfqws2, lua-скрипты, списки доменов, стратегии и `zapert.sh` (через промежуточную папку, с проверкой).
2. `zapert.sh start <стратегия>` запускает сторожа, который запускает nfqws2 и ждёт его (`wait`, без опроса),
   затем добавляет правила iptables/ip6tables в таблицу `mangle` (очередь NFQUEUE 201, цепочки
   `zapert_out` / `zapert_in`). В очередь попадают только первые пакеты соединений на портах
   YouTube/Discord, остальной трафик идёт мимо. Если правила не встали, запуск откатывается целиком.
3. Сторож и nfqws2 выносятся из группы процессов приложения: закрытие или заморозка приложения их не
   задевает. Упавший nfqws2 сторож поднимает сразу, но не больше 5 раз за 5 минут.
4. Все команды управления идут через одну root-оболочку и одну очередь (приложение, плитка и автозапуск
   не мешают друг другу), а на стороне скрипта — через блокировку.

Обрабатывается только трафик самого телефона (`OUTPUT/INPUT`), раздача не трогается.

## Известные ограничения

- Профиль `GooglevideoWS` (YouTube WS) объявляет серверу TCP window scale = 1, а `wssize_compensate`
  должен поправлять окно в каждом исходящем пакете соединения. Если пакеты ограничены первыми девятью
  (connbytes), окно после этого схлопывается и видео подвисает. Поэтому на телефоне YouTube WS выключен
  по умолчанию, а при включении через nfqws2 идут все исходящие пакеты на 443 (больше нагрузка).

## Стратегии

Все 24 стратегии `general*.bat` из zapret-discord-youtube 2.0.0 переведены скриптом
[`tools/convert_strategies.py`](tools/convert_strategies.py): опции WinDivert (`--wf-*`) убраны, профили
Game Filter выключены, YouTube WS в режиме `ws-disorder`. В файле стратегии одна строка — один аргумент nfqws2,
`@LUA@`, `@LISTS@`, `@BIN@` заменяются путями на телефоне. Конвертер сначала проверяет весь набор и только
потом заменяет файлы.

Обновить стратегии из нового пака Flowseal:

```
python tools/convert_strategies.py "<папка zapret-discord-youtube>" app/src/main/assets/zapret/strategies
```

Версия nfqws2 должна совпадать с lua-скриптами пака (`NFQWS2_COMPAT_VER`). Сейчас: nfqws2 **v1.0.7**,
из релиза zapret2: `binaries/android-arm64/nfqws2` (в assets `bin/nfqws2`), sha256
`9eb655ece579569741cf6514fcef4b71838660b0f346b4a43c04cbde2bfca280`, и `binaries/android-arm/nfqws2`
(в assets `bin/nfqws2-arm`), sha256 `9134edecfec1f405298680a67e49c03dadc3c9a25026438de55888426863befa`.

## Сборка

```
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`. Проект открывается и в Android Studio.

Релиз (`assembleRelease`) подписывается ключом из `keystore.properties` рядом с `settings.gradle.kts`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; файл и ключ в git не попадают). Без него APK
собирается неподписанным.

## Устройство кода

- `core/Root` — одна постоянная su-оболочка с общим тайм-аутом на команду.
- `core/Zapret` — отдельные root-операции: установка файлов, запуск, остановка, статус, список сайтов.
- `core/Controller` — единственное место, которое меняет состояние: очередь операций для приложения,
  плитки и автозапуска.
- `core/` — ещё стратегии, настройки, тема и язык, плитка, автозапуск (`BootReceiver` → `AutostartJob`).
- `MainViewModel` — состояние для интерфейса, `ui/` — интерфейс ([docs/DESIGN.md](docs/DESIGN.md)).
- `assets/zapret/zapert.sh` — всё, что выполняется на телефоне с root.

## Лицензия

[MIT](LICENSE). Сторонние компоненты (nfqws2 от bol-van, стратегии и скрипты от Flowseal) тоже под MIT,
их тексты лицензий в [licenses/](licenses/) и в приложении на экране «О приложении».
