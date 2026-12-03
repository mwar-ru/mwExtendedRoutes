## mwExtendedRoutes v0.2.2 — Фикс Non-Root TUN (cmfa), mihomo latest (AmneziaWG 2.0), плитка шторки и список PROCESS-NAME

### Что нового и исправлено
- **Исправлена критическая ошибка Non-Root TUN (`open /data/system/packages.xml: permission denied`)**: ядро `libmwcore.so` теперь собирается с официальным флагом `-tags="with_gvisor,cmfa"`, который отключает root-вызов `buildAndroidRules` в `mihomo/listener/sing_tun` и сохраняет наш Non-Root `PROCESS-NAME` резолвер через JNI.
- **Обновлено ядро `MetaCubeX/mihomo` до последней стабильной версии (`@latest`)**: полная поддержка диапазонов `amnezia-wg-option.h1..h4` (AmneziaWG 2.0) и отображение точной версии ядра на дашборде.
- **Исправлено «залипание» значка VPN при ошибке запуска**: закрывается дублированный `coreTunFd` и останавливается foreground-служба.
- **Быстрый запуск/выключение из шторки Android (`MwTileService`)**: синхронизация состояния («Активен» / «Выкл») и автозапрос разрешения VPN.
- **Новая вкладка «Приложения» (`PROCESS-NAME`)**: список всех приложений телефона с поиском и копированием `packageName` / правил `DIRECT` / `PROXY` в одно касание.

### Установка
Скачайте подписанный `mwExtendedRoutes-v0.2.2-release.apk` из раздела Assets ниже или нажмите «Проверить» → «Скачать и установить» прямо в приложении.
