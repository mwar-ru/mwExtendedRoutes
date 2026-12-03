## mwExtendedRoutes v0.2.3 — Синхронизация версии APK и улучшенный PROCESS-NAME для fake-ip

### Что нового и исправлено
- **Исправлена версия и имя файла APK (`mwExtendedRoutes-v0.2.3-release.apk`, `versionCode = 5`)**: устранена причина пропуска `app/build.gradle.kts` в Git stat-cache (фиксированная дата в ZIP + одинаковый размер файла). Добавлена автоматическая синхронизация `versionName` с тегом `v*` в GitHub Actions — приложение больше не будет предлагать установить ту же версию повторно.
- **Улучшен Non-Root `PROCESS-NAME` в режиме `fake-ip`**: `uid_finder` теперь сначала передаёт в `ConnectivityManager.getConnectionOwnerUid` исходный адрес сокета `RawDstAddr` (`198.18.x.y`) с фолбэком на `DstIP`, благодаря чему `packageName` корректно определяется и для TCP-соединений через `fake-ip`.
- **Полная работоспособность ядра `mihomo` Non-Root (`with_gvisor,cmfa`)**: DNS hijack, TLS Sniffer, AmneziaWG 2.0, плитка шторки Quick Settings и вкладка «Приложения».

### Установка
Скачайте подписанный `mwExtendedRoutes-v0.2.3-release.apk` из раздела Assets ниже или нажмите «Проверить» → «Скачать и установить» прямо в приложении.
