# Changelog

Все значимые изменения в проекте **mwExtendedRoutes** фиксируются в этом файле.

## [v0.2.0] — Этап 1 + Этап 2 + Автообновление: Android VpnService + libmwcore.so (mihomo) + PROCESS-NAME
### Добавлено
- Полноценный собираемый Android-проект (Gradle 8.10.2, AGP 8.7.2, Kotlin 2.0.21, Jetpack Compose Material 3).
- `MwVpnService` (`tun0`, MTU 9000, `198.18.0.1/16`, DNS `198.18.0.2`, foreground-уведомление) и `MwTileService` (Quick Settings Tile).
- Go CGO ядро `core-go` → `libmwcore.so` (`arm64-v8a` / `x86_64`) на базе `MetaCubeX/mihomo` (`-tags with_gvisor`).
- `protect_dialer` (`dialer.DefaultSocketHook` → JNI `VpnService.protect(fd)`).
- `uid_finder` (`process.DefaultPackageNameResolver` → JNI `ConnectivityManager.getConnectionOwnerUid` с in-memory кэшем).
- Автообновление приложения (`UpdateManager.kt` + `FileProvider` + `REQUEST_INSTALL_PACKAGES`): проверка последнего GitHub Release, автоскачивание и запуск установки APK, а также прямая резервная ссылка.
- UI на Jetpack Compose: Дашборд + блок автообновления, Редактор `config.yaml` с сохранением и горячей перезагрузкой, Логи ядра в реальном времени.
- Обновлён `.github/workflows/android-build.yml` для полной облачной сборки `libmwcore.so` + подписанного Release APK + автоматического GitHub Release.

## [v0.1.0-prep] — Подготовка репозитория и CI/CD
### Добавлено
- Базовая структура репозитория, `.gitignore`, `README.md`, проверка секретов подписи Android в GitHub Actions.
