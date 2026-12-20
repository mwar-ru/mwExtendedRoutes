## mwExtendedRoutes v1.1.2 — Протокол TCP/UDP в топологии, автоскролл YAML и фикс DNS/FakeIP на ПК

> **Дельта изменений относительно опубликованного релиза `v1.1.1`**

### Что нового в v1.1.2
- **Отображение протокола `TCP` / `UDP` в топологии и соединениях (`DesktopApp.kt`, `DesktopCoreClient.kt`, `NetworkMonitorUi.kt`)**:
  - На ПК и Android в карточках правой колонки топологии и во вкладке «Все соединения» на ПК теперь отображается протокол (`TCP`, `UDP` или `TCP+UDP`) с поддержкой поиска по `tcp` / `udp`.
- **Автоскролл редактора YAML при выделении текста за край экрана (`DesktopApp.kt`, `MainActivity.kt`)**:
  - При перетаскивании выделения мышью или ручками выделения на Android к краю или за пределы области просмотра редактор плавно прокручивается (вертикально и горизонтально на ПК, вертикально на Android) и продолжает расширять выделение.
- **Улучшенная синхронизация DNS/FakeIP на ПК (`DesktopModels.kt`, `DesktopApp.kt`)**:
  - Эталонный конфиг ПК приведён к стандарту Android (`profile.store-fake-ip: true`, `cache-algorithm: arc`, `use-hosts: true`, `fake-ip-filter`, `proxy-server-nameserver`), добавлен `tcp://any:53` в `tun.dns-hijack`, runtime-сборка сохраняет `store-fake-ip: true` в режиме `fake-ip`, а горячий reload в TUN очищает системный DNS-кэш Windows.

### Установка
- **Android**: скачайте `mwExtendedRoutes-v1.1.2-release.apk` либо нажмите кнопку скачивания в шапке приложения / «↑ Скачать и установить» в Настройках.
- **Windows x64**: скачайте `mwExtendedRoutes-windows-x64-v1.1.2.zip`, обновитесь в 1 клик в **Настройки → Система и оформление** или выполните команду PowerShell из `README.md`.
- **Linux x64**: скачайте `mwExtendedRoutes-linux-x64-v1.1.2.tar.gz` или выполните команду Bash из `README.md`.
