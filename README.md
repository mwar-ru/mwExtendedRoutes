# mwExtendedRoutes

Кроссплатформенный маршрутизатор для **Android (Non-Root)**, **Windows x64** и **Linux x64**:
- **Единое ядро маршрутизации**: `MetaCubeX/mihomo` latest (`libmwcore.so` на Android и `mwcore-desktop` на Windows/Linux, включая AmneziaWG 2.0), 100% совместимость с `config.yaml`, режимы **Rules / Только прил. / Global / Direct**, переключатель DNS **`fake-ip` / `redir-host`** в 1 клик, живое переключение узлов в `proxy-groups`, замер пинга и отключаемый обход локальной сети (LAN / SMB)
- **Desktop-версия (Windows x64 & Linux x64)**: Compose Multiplatform + нативные системные шрифты ОС (**Segoe UI / Cascadia Mono** на Windows, **Inter / Ubuntu / Noto** на Linux) + мультиразмерные Mitchell-Netravali иконки (`16..256 px`) + адаптивная мобильная вертикальная вёрстка (`< 760 dp`, мин. `360×540`), режим Системного прокси и TUN (`wintun.dll` / `utun`), список процессов ОС и совместимость профилей через **JSON v1**
- **Zapret (только Desktop)** на базе `Flowseal/zapret-discord-youtube` (встроенная рекомендуемая версия **v2.0.0**): автопоиск `./zapret`, относительные пути без ошибок на пробелах, автосоздание списков, запрос прав администратора (UAC) на ходу, автообновление, настраиваемый список из 16+ сайтов и авто-тест всех стратегий с замером скорости Топ-3 / 5 / 10 / Все и отменой на ходу
- **TG-WS-Proxy (Android + Windows + Linux)** на базе `Flowseal/tg-ws-proxy` (встроенная Go-реализация **v1.12.0** с прогретым WSS-пулом ~70 мс): автономный запуск в 1 тумблер и кнопка «📲 Подключить в Telegram» (`tg://socks`) без необходимости прописывать в `config.yaml` или запускать основной VPN
- **Встроенный ByeDPI (`libciadpi.so` / `ciadpi`) и PWDTT (`libpwdtt.so` / `pwdtt`)**: полный паритет Android и Desktop — 65+ пресетов (`romanvht/ByeByeDPI`), синхронизация с GitHub, избранные/недавние/пользовательские пресеты, 4-поточный параллельный тестер стратегий/SNI/скорости, анти-петля TUN и конструктор цепочек прокси `dialer-proxy` с нумерацией шагов
- **Мониторинг в реальном времени (вкладка Log)** и **гибкая система тем**: адаптивная топология «Прокси → Активные адреса / Приложения», учёт трафика, акцентные темы с ползунками влияния **0–100%** для кнопок и фонов, профили по устройствам/сетям, подписки, Geo-базы и автообновление из GitHub Releases

## Текущий статус — v0.6.3
- [x] Этапы 1–5: VpnService, `libmwcore.so`, Non-Root `PROCESS-NAME`, ByeDPI + тестеры + тест скорости, PWDTT, цепочки прокси, живая топология/использование (`v0.1.0`–`v0.4.8`)
- [x] Этап 6: Профили по устройствам/сетям, JSON v1 синхронизация, подписки, Geo-базы, 5-вкладочный UI, тональные акцентные темы с ползунками 0–100%, адаптивная топология, нумерованный конструктор цепочек (`v0.5.0`–`v0.5.4`)
- [x] Этап 7: **Windows x64 & Linux x64 Desktop** (Compose Multiplatform + `mwcore-desktop`), **Zapret v2.0.0**, встроенный **TG-WS-Proxy v1.12.0** (~70 мс), мобильная вертикальная вёрстка на ПК, нативные шрифты ОС, Mitchell-Netravali мультиразмерная иконка и полный паритет 65+ пресетов/тестеров ByeDPI и Zapret (`v0.6.0`–`v0.6.3`)

## Облачная сборка и релизы (GitHub Actions)
При каждом push / теге `v*` автоматически собираются все 3 платформы:
- **Android**: подписанный Release APK (`arm64-v8a` + `x86_64`)
- **Windows x64**: портативный архив (`mwExtendedRoutes-windows-x64-v0.6.3.zip`, включая `mwcore-desktop.exe`, `ciadpi.exe`, `pwdtt.exe`, `wintun.dll` и рекомендуемый `zapret v2.0.0`)
- **Linux x64**: портативный архив (`mwExtendedRoutes-linux-x64-v0.6.3.tar.gz`, включая `mwcore-desktop`, `ciadpi`, `pwdtt` и `zapret v2.0.0`)
- [Actions](https://github.com/mwar-ru/mwExtendedRoutes/actions) · [Releases](https://github.com/mwar-ru/mwExtendedRoutes/releases)
