## mwExtendedRoutes v0.9.1 — Обновление встроенного ядра MetaCubeX/mihomo до v1.19.35

> **Дельта изменений относительно опубликованного релиза `v0.9.0`**

### Что нового в v0.9.1
- **Актуализация ядра `MetaCubeX/mihomo` до `v1.19.35` (Android + Windows + Linux)**:
  - Зафиксирована версия `github.com/metacubex/mihomo v1.19.35` в `core-go/go.mod`, сборочных скриптах Android/Desktop и дефолтном манифесте версий модулей.
  - Встроены все исправления `mihomo v1.19.35`: исправление пропусков правил `PROCESS-NAME`/`PROCESS-PATH` на Linux при завершении процессов, устранение самозацикливания DIRECT UDP при коллизии портов, исправления IPv6 в `sing-tun` (`v0.4.30`), исправления сниффера (не кэширует пустые закрытые соединения), сброс зависших DNS-запросов при `ResetConnection`, приведение доменов к нижнему регистру при сопоставлении правил, фиксы XHTTP/Hysteria2/ShadowTLS/TUIC и включение WASM-компилятора `wazero` на Android.
  - Проверена полная совместимость с существующими Go-хуками (`DefaultSocketHook`, `DefaultPackageNameResolver`, `executor`, `resolver`, `statistic`) и схемой `config.yaml`.

### Установка
- **Android**: скачайте `mwExtendedRoutes-v0.9.1-release.apk` либо нажмите кнопку обновления в шапке приложения / «↑ Обновить до v0.9.1» в Настройках.
- **Windows x64**: скачайте `mwExtendedRoutes-windows-x64-v0.9.1.zip`, обновитесь в 1 клик в **Настройки → Система и оформление** или выполните команду PowerShell из `README.md`.
- **Linux x64**: скачайте `mwExtendedRoutes-linux-x64-v0.9.1.tar.gz` или выполните команду Bash из `README.md`.
