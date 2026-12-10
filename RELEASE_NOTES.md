## mwExtendedRoutes v0.7.4 — Ярлык .desktop в меню Linux, профиль «Профиль <Имя устройства>», ручной замер скорости у каждой стратегии и исправление 0 Mbps в тестах Zapret / ByeDPI

> **Дельта изменений относительно опубликованного релиза `v0.7.3`**

### Что нового и исправлено в v0.7.4
- **Регистрация в списке программ Linux (`.desktop` + иконки `hicolor` / `pixmaps`) при установке, обновлении со старой версии и запуске (`DesktopLinuxMenuIntegration`, `Main.kt`, `DesktopEngines.kt`, `README.md`, `android-build.yml`)**:
  - Автоматическое создание `~/.local/share/applications/mwextendedroutes.desktop` (с учётом `XDG_DATA_HOME`), распаковка иконок `256/128/64/48 px` в `~/.local/share/icons/hicolor/...` и `~/.local/share/pixmaps/mwextendedroutes.png`, установка `StartupWMClass=mwExtendedRoutes` и вызов `update-desktop-database` / `xdg-desktop-menu forceupdate`.
  - Выполняется при каждом старте на Linux (поэтому даже при обновлении со старой версии через встроенный апдейтер программа сразу появляется в меню приложений GNOME/KDE/XFCE/Cinnamon/Rofi), а также в `apply-update.sh` и Bash-скрипте установки из `README.md`.
- **Название профиля по умолчанию «Профиль <Имя устройства>» — ПК + Android (`ProfileStore.kt`, `SettingsViews.kt`, `DesktopEngines.kt`, `DesktopModels.kt`)**:
  - Начальный профиль теперь именуется `Профиль <Имя устройства>`, а существующий стандартный профиль со старым названием «Основной» / «Основной профиль» автоматически переименовывается.
- **Ручной замер скорости (`⚡ Скорость` / `⚡ Скорость ↻`) у каждого результата теста стратегий и SNI — ПК + Android (`DesktopApp.kt`, `DashboardByeDpiViews.kt`)**:
  - На каждой карточке результата теста стратегий (и внутри раскрытого рейтинга SNI) на ПК и на Android доступна наглядная кнопка ручного запуска/перепроверки скорости (`⚡ Скорость` / `⚡ Скорость ↻`), временно приостанавливающая глобальный движок DPI на время изолированного замера.
- **Исправление `0.0 Mbps` у стратегий Zapret и части стратегий ByeDPI при успешном прохождении сайтов — ПК + Android (`ZapretManager.kt`, `DesktopEngines.kt`, `ByeDpiManager.kt`)**:
  - Замер скорости переведён с единственного `speed.cloudflare.com/__down` на мульти-таргетный каскад: YouTube (`www.youtube.com` + `/s/player/.../base.js` ~2.4 МБ, `i.ytimg.com`), Google CDN (`ajax.googleapis.com/ajax/libs/threejs/r128/three.min.js`), jsDelivr и Cloudflare с заголовками `Referer`/`Origin` и поддержкой HTTP 301/302 редиректов.
  - Исключён сброс накопленных байт в `0.0` при обрыве или таймауте сокета в конце потока; в `DesktopByeDpiManager` исправлены `ensureTtlGuard` (распознавание компактных `-t6`/`-Qr`/`-S` и вставка перед `-a1`), инъекция `-n <sni>`, ротация портов и ожидание готовности локального SOCKS5 порта.
- **Устранение ложных уведомлений внешней JSON-синхронизации на Android, автоскрытие плашки через 5 с и защита от запроса перезапуска при нулевых изменениях (`+0 / -0`) (`ProfileStore.kt`, `MainActivity.kt`, `DesktopApp.kt`)**:
  - `checkExternalSync` сверяет нормализованный YAML с текущим конфигом; запись в SAF защищена `syncIoLock` и `truncate(0L)`; экспорт JSON в «Загрузки» не меняет `updatedAtMs`; плашка синхронизации автоматически скрывается через 5 секунд, а баннер перезапуска снимается при нулевом diff.

### Установка
- **Android**: скачайте `mwExtendedRoutes-v0.7.4-release.apk` либо нажмите «↑ Обновить до v0.7.4» в Настройках приложения.
- **Windows x64**: скачайте `mwExtendedRoutes-windows-x64-v0.7.4.zip`, обновитесь в 1 клик в **Настройки → Система и оформление** или выполните команду PowerShell из `README.md`.
- **Linux x64**: скачайте `mwExtendedRoutes-linux-x64-v0.7.4.tar.gz` или выполните команду Bash из `README.md`.
