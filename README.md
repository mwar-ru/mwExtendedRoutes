# mwExtendedRoutes

Единый Non-Root Android-маршрутизатор (`arm64-v8a` / `x86_64`):
- **Ядро маршрутизации**: `MetaCubeX/mihomo` latest (`libmwcore.so`, `with_gvisor,cmfa`, включая AmneziaWG 2.0), 100% совместимость с `config.yaml`, режимы **Rules / Global / Direct**, живое переключение узлов в `proxy-groups`, замер пинга (delay test) и отключаемый обход локальной сети (LAN / SMB)
- **Профили по устройствам и сетям + общая синхронизация (JSON v1)**: единый массив профилей с привязкой к имени устройства (`deviceBindings`), авто-переключение по Wi-Fi / Мобильной сети / SSID, синхронизация через локальный SAF-файл (для облачных папок Syncthing / Яндекс.Диск / Nextcloud) и полный экспорт/импорт бэкапа
- **Подписки и Geo-базы**: загрузка подписок (Clash YAML / Base64 URI) с парсингом трафика `subscription-userinfo` и скачивание `geoip.metadb` / `geosite.dat` / `country.mmdb`
- **Встроенный ByeDPI (`libciadpi.so`) и PWDTT (`libpwdtt.so`)**: параллельный 4-поточный тестер стратегий с перебором SNI и тестом скорости Топ-N (YouTube + CDN), цепочки прокси `dialer-proxy` и инлайн-редактор правил подключений
- **Мониторинг в реальном времени в стиле MetaCubeXD (вкладка Log)**: 3 режима — **Журнал**, **Топология сети** и **Использование** через прямой нативный JNI-мост `mihomo`
- **Упорядоченный 5-вкладочный UI и темы**: *Главная / Apps / YAML / Log / Настройки (Профили · Подписки · Система)*, настраиваемые акцентные цвета (пресеты, HSV-палитра и ручной HEX), сохранение скролла и свёрнутости блоков, `MwTileService`, `BootReceiver` и автообновление APK из GitHub Releases

## Текущий статус — v0.5.1
- [x] Этапы 1–5: VpnService, `libmwcore.so`, Non-Root `PROCESS-NAME`, ByeDPI + тестеры + тест скорости, PWDTT, цепочки прокси, живая топология/использование MetaCubeXD (`v0.1.0`–`v0.4.8`)
- [x] Этап 6: Профили по устройствам и сетям, кроссплатформенный JSON-бэкап/синхронизация, подписки, Geo-базы, замер пинга и живое переключение `proxy-groups`, `BootReceiver`, 5-вкладочный UI и выбор акцентных цветов темы (`v0.5.0`–`v0.5.1`)

## Облачная сборка и релизы (GitHub Actions)
Подписанные APK автоматически собираются на `ubuntu-latest` и публикуются в:
- [Actions](https://github.com/mwar-ru/mwExtendedRoutes/actions)
- [Releases](https://github.com/mwar-ru/mwExtendedRoutes/releases)
