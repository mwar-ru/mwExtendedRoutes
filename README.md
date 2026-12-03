# mwExtendedRoutes

Единый Non-Root Android-маршрутизатор (`arm64-v8a` / `x86_64`):
- **Ядро маршрутизации**: `MetaCubeX/mihomo` (`libmwcore.so`, `with_gvisor`), 100% совместимость с `config.yaml`
- **Non-Root маршрутизация по приложениям**: `ConnectivityManager.getConnectionOwnerUid` → `PROCESS-NAME`
- **Встроенное автообновление**: загрузка и установка свежего APK прямо из GitHub Releases + резервная прямая ссылка
- **Встроенный ByeDPI (`libciadpi.so`)** *(Этап 3)*: локальный userspace SOCKS5 (`127.0.0.1:10809`)
- **Встроенный PWDTT (`core-go/pwdtt_embed`)** *(Этап 4)*: WireGuard поверх VK Calls TURN (`127.0.0.1:10808`, TCP + UDP)

## Текущий статус — v0.2.0 (Этап 1 + Этап 2 + Автообновление)
- [x] Подготовка репозитория, Android Keystore Secrets и GitHub Actions CI (`v0.1.0-prep`)
- [x] Каркас `MwVpnService` + сборка `libmwcore.so` (`MetaCubeX/mihomo`) + `protect(fd)` (`v0.2.0`)
- [x] Non-Root маппинг Android APK → `PROCESS-NAME` через JNI `getConnectionOwnerUid` (`v0.2.0`)
- [x] Автообновление из GitHub Releases с `FileProvider` и запросом разрешения на установку (`v0.2.0`)
- [ ] Встраивание ByeDPI (`libciadpi.so`) с защитой сокетов (Этап 3)
- [ ] Встраивание PWDTT (VK Calls TURN + WireGuard netstack) (Этап 4)
- [ ] Авто-инжект прокси, REST API :9090 UI и конструктор правил по APK (Этапы 5–6)

## Облачная сборка и релизы (GitHub Actions)
Подписанные APK автоматически собираются на `ubuntu-latest` и публикуются в:
- [Actions](https://github.com/mwar-ru/mwExtendedRoutes/actions)
- [Releases](https://github.com/mwar-ru/mwExtendedRoutes/releases)
