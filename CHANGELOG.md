# Changelog

Все значимые изменения в проекте **mwExtendedRoutes** фиксируются в этом файле.

## [v0.1.0-prep] — Подготовка репозитория и CI/CD
### Добавлено
- Настроена структура репозитория с раздельным хранением `.git` вне OneDrive.
- Добавлен `.gitignore` с защитой от утечки ключей подписи Android (`*.jks`, `*.keystore`).
- Добавлен GitHub Actions workflow `.github/workflows/android-build.yml` для проверки секретов подписи и последующей сборки `libmwcore.so`, `libciadpi.so` и подписанного Release APK.
- Добавлен шаблон `app/signing-config-snippet.gradle.kts` для чтения параметров подписи из CI-переменных.
