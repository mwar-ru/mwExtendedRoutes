## mwExtendedRoutes v1.2.0 — TARVIS v23, улучшения роутинга и качества соединения, выбор TUN-стека и исправление пиктограмм «?»

> **Дельта изменений относительно опубликованного релиза `v1.1.8`**

### Что нового в v1.2.0
- **Обновление встроенного TARVIS (`Ivan4537/WDTT-Plus`) до `v23` (`build-desktop-linux.sh`, `build-desktop-windows.ps1`, `DesktopEngines.kt`, `PwdttManager.kt`, `MainActivity.kt`)**:
  - Поднята отображаемая версия встроенного клиента до `23` и добавлен `GOTOOLCHAIN=auto` в скрипты сборки Windows/Linux (для `go 1.26` в `v23`).
  - Усилен выбор физического адаптера и `-underlay-dns` на Windows с учётом новых ограничений `v23` (фильтруются отключённые адаптеры, интерфейсы `tarvis`, адреса `0.*`, `127.*`, `169.254.*`, `198.18.*` и multicast).
  - Добавлен перевод новых кодов ошибок VK из `v23` (`VK_7`, `VK_15`, `VK_1051`, `AUTH_REQUIRED`, `SESSION_RECOVERY_WAIT`, обновлённый `CALL_UNAVAILABLE`).
- **Улучшения роутинга и стабильности соединения на ПК и Android**:
  - **Стек TUN и NAT на ПК (`DesktopModels.kt`, `DesktopEngines.kt`, `DesktopApp.kt`)**: в Настройках Desktop добавлен выбор стека TUN (`gVisor` по умолчанию / `Mixed`), а в runtime-блок `tun:` на ПК и Android добавлен `endpoint-independent-nat: true` для более стабильного UDP/WebRTC/игр.
  - **Устойчивый DNS и `direct-nameserver` (`DesktopModels.kt`, `CoreState.kt`)**: в эталонные конфиги ПК и Android добавлены `keep-alive-idle: 15`, `keep-alive-interval: 15`, `respect-rules: true`, `direct-nameserver` (`77.88.8.8`, `system`) для быстрого локального резолва DIRECT/РФ-сайтов, отказоустойчивые `default-nameserver`/`proxy-server-nameserver`/`nameserver` (с Quad9) и расширенный `fake-ip-filter` (`+.pool.ntp.org`, `+.stun.*`, `+.turn.*`, `calls.vk.com`, `+.myteam.mail.ru`).
  - **Сброс зависших сокетов при reload и смене сети (`DesktopApp.kt`, `MwVpnService.kt`)**: при горячем применении конфига закрываются старые соединения для мгновенного переключения на новые маршруты; на Android при переходе `Wi-Fi ↔ Мобильная` автоматически перепривязывается сеть (`setUnderlyingNetworks(null)`), сбрасываются подвисшие сокеты mihomo и перезапускается активный WDTT-туннель.
  - **Защита от утечек и задержек IPv6 на Android (`CoreState.kt`, `MwVpnService.kt`, `SettingsViews.kt`, `MainActivity.kt`, `ProfileStore.kt`)**: при `ipv6: false` в конфиге добавлен перехват IPv6-маршрута в TUN (с уважением обхода локальной сети LAN) для мгновенного перехода приложений на IPv4 без 15–30 сек задержек Happy Eyeballs и утечек мимо VPN; настройка переключается в Настройках с поддержкой diff и отката.
  - **Ускоренное переключение правил «Приоритет» (`DesktopEngines.kt`, `ProxyLinkParser.kt`)**: для автогенерируемых `fallback`-групп заданы `expected-status: 204`, `interval: 25`, `timeout: 2500`, `max-failed-times: 2`, `lazy: true`.
- **Выравнивание пиктограмм подсказок «?» (`DesktopApp.kt`, `MainActivity.kt`)**:
  - Устранено смещение знака `?` вниз внутри круглых кнопок подсказок на ПК и Android за счёт явного центрирования высоты строки (`LineHeightStyle`).

### Установка
- **Android**: скачайте `mwExtendedRoutes-v1.2.0-release.apk` либо нажмите кнопку скачивания в шапке приложения / «↑ Скачать и установить» в Настройках.
- **Windows x64**: скачайте `mwExtendedRoutes-windows-x64-v1.2.0.zip`, обновитесь в 1 клик в **Настройки → Система и оформление** или выполните команду PowerShell из `README.md`.
- **Linux x64**: скачайте `mwExtendedRoutes-linux-x64-v1.2.0.tar.gz` или выполните команду Bash из `README.md`.
