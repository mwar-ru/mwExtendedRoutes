# Changelog

Все значимые изменения в проекте **mwExtendedRoutes** фиксируются в этом файле.

## [v0.3.0] — Этап 3: Встроенный ByeDPI (`libciadpi.so` на `127.0.0.1:10809`) и управление стратегиями
### Добавлено
- Скрипт кросс-компиляции `scripts/build-byedpi.sh` и шаг в GitHub Actions CI: сборка свежего `hufrea/byedpi` (`ciadpi`) под Android NDK r26d (`arm64-v8a` и `x86_64`) в `jniLibs/*/libciadpi.so`.
- Менеджер `ByeDpiManager.kt` + `ByeDpiPrefs`: автоматический запуск/остановка локального SOCKS5 `127.0.0.1:10809`, потоковый перехват логов в `[ByeDPI]`, изоляция сбоев и горячий перезапуск (`ACTION_RESTART_BYEDPI`) без разрыва `tun0`.
- Карточка управления ByeDPI на вкладке **«Главная»**: переключатель вкл/выкл, индикатор статуса, 5 готовых пресетов обхода DPI и поле произвольных аргументов `ciadpi`.

## [v0.2.4] — Конфиг из 3 частей + продвинутый редактор (поиск, подсветка YAML, история версий, undo, фикс скролла)
### Добавлено и улучшено
- Конфигурация разделена на 3 независимых раздела (**1. Основной**, **2. Прокси**, **3. Правила**), которые при сохранении склеиваются в единый `config.yaml`.
- Добавлена безопасная миграция: старый `config.yaml` переносится целиком в раздел «3. Правила» с предупреждением и бэкапом в историю, без поломки текущего VPN до сохранения.
- Поиск по тексту раздела с подсчётом совпадений, подсветкой и плавной автопрокруткой (`TextLayoutResult.getBoundingBox` + `ScrollState`).
- Независимое сохранение скролла, курсора и 20-шагового Undo для каждого из 3 разделов + изоляция редактора от перерисовок логами VPN.
- Подсветка синтаксиса YAML и правил `mihomo` (`YamlHighlighter.kt`).
- Постоянная история версий на диске (`ConfigHistoryManager.kt`): до 20 последних сохранённых снимков (все 3 части) с датой, временем и возможностью задавать/переименовывать названия версий.
- Диалог подтверждения сброса (сбросить текущий раздел или все 3 раздела к актуальному демо-конфигу `mihomo` с `PWDTT`, `ByeDPI`, `wgProxy`, `vlessProxy`, `Hysteria2Proxy`, `AmneziaWGProxy`) — история версий при сбросе не очищается.
- Во вкладке **«Прилож.»** по кнопке **Proxy ▾** добавлен выбор конкретной `proxy-group` из подключённых в текущем конфиге (`extractProxyGroupsFromYaml`).

## [v0.2.3] — Синхронизация версии APK и улучшенный PROCESS-NAME в fake-ip
### Исправлено и улучшено
- Исправлена версия и имя файла релизного APK (`versionName = "0.2.3"`, `versionCode = 5`, `mwExtendedRoutes-v0.2.3-release.apk`) и добавлена автоматическая подстановка версии из тега `v*` в GitHub Actions (`ANDROID_VERSION_NAME`).
- Улучшен `core-go/uid_finder/uid_finder.go`: приоритет исходного `metadata.RawDstAddr` / `RawSrcAddr` с фолбэком на `DstIP` для стабильного определения `PROCESS-NAME` у TCP-соединений в режиме `fake-ip`.

## [v0.2.2] — Фикс Non-Root TUN (cmfa), mihomo latest (AmneziaWG 2.0), плитка шторки и вкладка «Приложения»
### Исправлено и добавлено
- Добавлен Go build tag `cmfa` (`-tags="with_gvisor,cmfa"`) при сборке `libmwcore.so` — полностью устранена ошибка `Start TUN listening error: build android rules: read packages list: open /data/system/packages.xml: permission denied` на Non-Root Android, а `process.DefaultPackageNameResolver` больше не перезаписывается root-резолвером.
- Нормализованы переносы строк `CRLF → LF` в `injectAndroidTunBlock` при инъекции `tun:` блока.
- Обновлено ядро `MetaCubeX/mihomo` до последней стабильной версии (`@latest` на Go `stable`) с поддержкой AmneziaWG 2.0 (`h1..h4` диапазоны) и пробросом точной версии через `-ldflags`.
- Устранена утечка дублированного `coreTunFd` при ошибке запуска и доработана плитка Quick Settings (`MwTileService`).
- Добавлена вкладка **«Приложения»** в Android UI для поиска и копирования `PROCESS-NAME` и готовых правил `DIRECT` / `PROXY`.

## [v0.2.1] — Технический тег
- Заменено релизами `v0.2.2` и `v0.2.3`.

## [v0.2.0] — Этап 1 + Этап 2 + Автообновление: Android VpnService + libmwcore.so (mihomo) + PROCESS-NAME
### Добавлено
- Полноценный собираемый Android-проект (Gradle 8.10.2, AGP 8.7.2, Kotlin 2.0.21, Jetpack Compose Material 3).
- `MwVpnService` (`tun0`, MTU 9000, `198.18.0.1/16`, DNS `198.18.0.2`, foreground-уведомление) и `MwTileService` (Quick Settings Tile).
- Go CGO ядро `core-go` → `libmwcore.so` (`arm64-v8a` / `x86_64`) на базе `MetaCubeX/mihomo`.
- `protect_dialer` (`dialer.DefaultSocketHook` → JNI `VpnService.protect(fd)`) и `uid_finder` (`process.DefaultPackageNameResolver` → JNI `ConnectivityManager.getConnectionOwnerUid`).
- Автообновление приложения из GitHub Releases (`UpdateManager.kt` + `FileProvider` + `REQUEST_INSTALL_PACKAGES`).

## [v0.1.0-prep] — Подготовка репозитория и CI/CD
### Добавлено
- Базовая структура репозитория, `.gitignore`, `README.md`, проверка секретов подписи Android в GitHub Actions.
