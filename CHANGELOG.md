# Changelog

Все значимые изменения в проекте **mwExtendedRoutes** фиксируются в этом файле.

## [v0.2.1] — Ядро mihomo (AmneziaWG 2.0), фикс tun0 FD, плитка шторки и список приложений
### Исправлено и улучшено
- Обновлено встроенное ядро `MetaCubeX/mihomo` до актуальной стабильной версии (`@latest` на Go `stable`) для полной поддержки диапазонов `amnezia-wg-option.h1..h4` (AmneziaWG 2.0).
- Исправлена утечка дублированного `coreTunFd` при ошибке запуска ядра (в `mihomo_embed.Start` добавлен `syscall.Close(tunFd)` при ошибке, а в `MwVpnService` — `stopForeground(STOP_FOREGROUND_REMOVE)` и `stopSelf()`), благодаря чему ключик VPN в статус-баре Android сразу исчезает при сбое.
- Доработана плитка в шторке `MwTileService`: автоматическая синхронизация через `TileService.requestListeningState`, подпись статуса («Активен» / «Выкл») и автозапрос разрешения VPN при первом нажатии.
- Добавлена вкладка **«Приложения»** в Android UI: список всех приложений устройства с поиском, фильтром системных пакетов и копированием `PROCESS-NAME` или готовых правил `DIRECT` / `PROXY` в одно касание.
- В `scripts/build-core.sh` добавлена автоматическая подстановка точной версии `mihomo` в `constant.Version` через `-ldflags`.

## [v0.2.0] — Этап 1 + Этап 2 + Автообновление: Android VpnService + libmwcore.so (mihomo) + PROCESS-NAME
### Добавлено
- Полноценный собираемый Android-проект (Gradle 8.10.2, AGP 8.7.2, Kotlin 2.0.21, Jetpack Compose Material 3).
- `MwVpnService` (`tun0`, MTU 9000, `198.18.0.1/16`, DNS `198.18.0.2`, foreground-уведомление) и `MwTileService` (Quick Settings Tile).
- Go CGO ядро `core-go` → `libmwcore.so` (`arm64-v8a` / `x86_64`) на базе `MetaCubeX/mihomo` (`-tags with_gvisor`).
- `protect_dialer` (`dialer.DefaultSocketHook` → JNI `VpnService.protect(fd)`).
- `uid_finder` (`process.DefaultPackageNameResolver` → JNI `ConnectivityManager.getConnectionOwnerUid` с in-memory кэшем).
- Автообновление приложения (`UpdateManager.kt` + `FileProvider` + `REQUEST_INSTALL_PACKAGES`): проверка последнего GitHub Release, автоскачивание и запуск установки APK, а также прямая резервная ссылка.
- UI на Jetpack Compose: Дашборд + блок автообновления, Редактор `config.yaml` с сохранением и горячей перезагрузкой, Логи ядра в реальном времени.

## [v0.1.0-prep] — Подготовка репозитория и CI/CD
### Добавлено
- Базовая структура репозитория, `.gitignore`, `README.md`, проверка секретов подписи Android в GitHub Actions.
