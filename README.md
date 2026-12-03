# mwExtendedRoutes

Единый Non-Root Android-маршрутизатор (`arm64-v8a` / `x86_64`):
- **Ядро маршрутизации**: `MetaCubeX/mihomo` latest (`libmwcore.so`, `with_gvisor,cmfa`, включая AmneziaWG 2.0), 100% совместимость с `config.yaml`
- **Модульный редактор `config.yaml` (3 части)**: «Основной», «Прокси», «Группы и правила» с подсветкой YAML, поиском с автопрокруткой, сохранением скролла/курсора, 20-шаговым Undo и историей до 20 версий с датой и временем
- **Non-Root маршрутизация по приложениям**: `ConnectivityManager.getConnectionOwnerUid` → `PROCESS-NAME` (включая `fake-ip` TCP/UDP) + встроенный справочник приложений устройства
- **Управление из шторки**: синхронизированная плитка Quick Settings (`MwTileService`) и уведомление с быстрой остановкой
- **Встроенное автообновление**: загрузка и установка свежего APK прямо из GitHub Releases + резервная прямая ссылка
- **Встроенный ByeDPI (`libciadpi.so`)** *(Этап 3)*: локальный userspace SOCKS5 (`127.0.0.1:10809`)
- **Встроенный PWDTT (`core-go/pwdtt_embed`)** *(Этап 4)*: WireGuard поверх VK Calls TURN (`127.0.0.1:10808`, TCP + UDP)

## Текущий статус — v0.2.4
- [x] Подготовка репозитория, Android Keystore Secrets и GitHub Actions CI (`v0.1.0-prep`)
- [x] Каркас `MwVpnService` + сборка `libmwcore.so` (`MetaCubeX/mihomo`) + `protect(fd)` + Non-Root `PROCESS-NAME` + автообновление (`v0.2.0`)
- [x] Non-Root сборка `with_gvisor,cmfa`, `mihomo @latest` (AmneziaWG 2.0), фикс утечки `tun0`, плитка шторки, вкладка «Приложения» и синхронизация версий APK (`v0.2.3`)
- [x] Конфиг из 3 частей + продвинутый редактор (подсветка YAML, поиск с прокруткой, сохранение скролла/курсора, Undo и история до 20 версий) (`v0.2.4`)
- [ ] Встраивание ByeDPI (`libciadpi.so`) с защитой сокетов (Этап 3)
- [ ] Встраивание PWDTT (VK Calls TURN + WireGuard netstack) (Этап 4)
- [ ] Авто-инжект прокси, REST API :9090 UI и конструктор правил по APK (Этапы 5–6)

## Облачная сборка и релизы (GitHub Actions)
Подписанные APK автоматически собираются на `ubuntu-latest` и публикуются в:
- [Actions](https://github.com/mwar-ru/mwExtendedRoutes/actions)
- [Releases](https://github.com/mwar-ru/mwExtendedRoutes/releases)
