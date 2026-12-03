# mwExtendedRoutes

Единый Non-Root Android-маршрутизатор (`arm64-v8a` / `x86_64`):
- **Ядро маршрутизации**: `MetaCubeX/mihomo` latest (`libmwcore.so`, `with_gvisor,cmfa`, включая AmneziaWG 2.0), 100% совместимость с `config.yaml`
- **Встроенный ByeDPI (`libciadpi.so`)**: локальный SOCKS5 (`127.0.0.1:10809`) со встроенными и пользовательскими пресетами стратегий и горячим перезапуском без разрыва `tun0`
- **Аккордеон-редактор `config.yaml` (3 сворачиваемых блока)**: «Основной», «Прокси», «Группы и правила» с адаптивной подсветкой YAML, Поиском и Заменой от курсора, 50-шаговым Undo/Redo, безлимитными именованными версиями и авто-историей до 20 сохранений
- **Non-Root маршрутизация по приложениям**: `ConnectivityManager.getConnectionOwnerUid` → `PROCESS-NAME` + вкладка «Приложения» с 4-режимной сортировкой, чекбоксами правил и быстрой вставкой
- **Управление из шторки**: синхронизированная плитка Quick Settings (`MwTileService`) и уведомление с быстрой остановкой
- **Встроенное автообновление**: загрузка и установка свежего APK прямо из GitHub Releases + кликабельная ссылка
- **Встроенный PWDTT (`core-go/pwdtt_embed`)** *(Этап 4)*: WireGuard поверх VK Calls TURN (`127.0.0.1:10808`, TCP + UDP)

## Текущий статус — v0.3.1
- [x] Подготовка репозитория, Android Keystore Secrets и GitHub Actions CI (`v0.1.0-prep`)
- [x] Каркас `MwVpnService` + сборка `libmwcore.so` (`MetaCubeX/mihomo`) + `protect(fd)` + Non-Root `PROCESS-NAME` + автообновление (`v0.2.0`)
- [x] Non-Root сборка `with_gvisor,cmfa`, `mihomo @latest` (AmneziaWG 2.0), фикс утечки `tun0`, плитка шторки, вкладка «Приложения» и синхронизация версий APK (`v0.2.3`)
- [x] Конфиг из 3 частей + продвинутый редактор (`v0.2.4`)
- [x] Встраивание ByeDPI (`libciadpi.so` на `127.0.0.1:10809`) + пресеты и управление стратегией в UI (`v0.3.0`, Этап 3)
- [x] UX/UI-обновление: адаптивная тема, аккордеон YAML с Поиском/Заменой, 50-шаговый Undo/Redo, пользовательские пресеты ByeDPI, чекбоксы и быстрая вставка приложений, настройка длины логов (`v0.3.1`)
- [ ] Встраивание PWDTT (VK Calls TURN + WireGuard netstack, `127.0.0.1:10808`) (Этап 4)
- [ ] Авто-инжект прокси, REST API :9090 UI и конструктор правил по APK (Этапы 5–6)

## Облачная сборка и релизы (GitHub Actions)
Подписанные APK автоматически собираются на `ubuntu-latest` и публикуются в:
- [Actions](https://github.com/mwar-ru/mwExtendedRoutes/actions)
- [Releases](https://github.com/mwar-ru/mwExtendedRoutes/releases)
