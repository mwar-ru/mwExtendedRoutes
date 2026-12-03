## mwExtendedRoutes v0.2.0 — Этап 1 + Этап 2 + Автообновление (Первый собираемый APK)

### Что нового
- **Единый системный `MwVpnService`**: поднятие `tun0` (`MTU 9000`, `198.18.0.1/16`, DNS `198.18.0.2`, `0.0.0.0/0`), foreground-уведомление с кнопкой остановки и плитка в шторке Android (`MwTileService`).
- **Нативное Go-ядро `libmwcore.so` (`arm64-v8a` + `x86_64`)**: встроено оригинальное ядро `MetaCubeX/mihomo v1.19` с тегом `with_gvisor` и передачей `tun0` через `file-descriptor`.
- **Защита сокетов от петли (`protect_dialer`)**: `dialer.DefaultSocketHook` вызывает `VpnService.protect(fd)` через JNI (в паре с `addDisallowedApplication`).
- **Non-Root `PROCESS-NAME` (`uid_finder`)**: `process.DefaultPackageNameResolver` вызывает `ConnectivityManager.getConnectionOwnerUid` через JNI с потокобезопасным кэшем `UID → packageName`.
- **Встроенное автообновление из GitHub Releases**: проверка новой версии, автоскачивание APK с прогрессом, запрос системного разрешения на установку из этого источника + запуск установки через `FileProvider`, а также резервная прямая ссылка на самый новый APK.
- **Интерфейс Jetpack Compose (Material 3)**: запуск/остановка VPN, карточка автообновления, редактор `config.yaml` с горячей перезагрузкой (`ReloadYaml`) и экран живых логов ядра.

### Установка
Скачайте подписанный `mwExtendedRoutes-v0.2.0-release.apk` из раздела Assets ниже и установите на устройство Android 8.0+ (`arm64-v8a` или эмулятор `x86_64`).
