# mwExtendedRoutes

Единый Non-Root Android-маршрутизатор (`arm64-v8a` / `x86_64`):
- **Ядро маршрутизации**: 100% совместимость с `config.yaml` от `MetaCubeX/mihomo`
- **Встроенный ByeDPI (`libciadpi.so`)**: локальный userspace SOCKS5 (`127.0.0.1:10809`) с нативным `VpnService.protect(fd)`
- **Встроенный PWDTT (`core-go/pwdtt_embed`)**: WireGuard поверх VK Calls TURN в userspace netstack (`127.0.0.1:10808`, TCP + UDP ASSOCIATE)
- **Non-Root маршрутизация по приложениям**: `ConnectivityManager.getConnectionOwnerUid` → правило `PROCESS-NAME`

## Облачная сборка (GitHub Actions)

Локальная сборка APK не требуется — каждый пуш в `main` или тег `v*` запускает workflow `.github/workflows/android-build.yml`.

### Обязательные GitHub Actions Secrets для подписи APK

Добавьте в `https://github.com/mwar-ru/mwExtendedRoutes/settings/secrets/actions`:

| Secret | Описание |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64-строка файла `release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | Пароль хранилища ключей (`storePassword`) |
| `ANDROID_KEY_ALIAS` | Имя ключа (например, `mwextendedroutes`) |
| `ANDROID_KEY_PASSWORD` | Пароль ключа (`keyPassword`) |

## Структура проекта

```text
mwExtendedRoutes/
├── .github/workflows/android-build.yml   # Облачная сборка NDK + Go + APK
├── app/                                  # Android-приложение (Kotlin + Jetpack Compose)
├── core-go/                              # Go CGO модуль libmwcore.so (mihomo + pwdtt)
├── native-byedpi/                        # CMake / NDK сборка hufrea/byedpi -> libciadpi.so
└── scripts/                              # Вспомогательные скрипты сборки для CI
```
