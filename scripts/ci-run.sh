#!/usr/bin/env bash
set -uo pipefail

STEP_NAME="${1:-Build Step}"
shift || true

LOG_FILE="$(mktemp)"
trap 'rm -f "$LOG_FILE"' EXIT

"$@" >"$LOG_FILE" 2>&1
EXIT_CODE=$?

if [[ $EXIT_CODE -eq 0 ]]; then
  echo "::group::Лог сборки: $STEP_NAME (нажмите чтобы развернуть)"
  cat "$LOG_FILE"
  echo "::endgroup::"
  echo "✅ [OK] $STEP_NAME"
  exit 0
fi

echo "::group::Полный сырой лог: $STEP_NAME (развернуть только при необходимости)"
cat "$LOG_FILE"
echo "::endgroup::"

FAILED_TASKS="$(grep -E '^> Task .* FAILED' "$LOG_FILE" | awk '!seen[$0]++' || true)"

# Извлекаем только реальные строки ошибок (Kotlin e:, C/Go/NDK error:, fatal:, Caused by:, Exception, undefined reference, Execution failed)
# и убираем длинные префиксы путей раннера + вторичный шум вывода типов Kotlin
COMPACT_ERRORS="$(grep -E '(^e: |[Ee]rror:|FATAL:|fatal error:|Caused by:|MethodTooLarge|ClassTooLarge|OutOfMemoryError|Exception:|undefined reference|cannot find|Execution failed for task)' "$LOG_FILE" \
  | sed -E 's|file:///home/runner/work/[^/]+/[^/]+/||g; s|/home/runner/work/[^/]+/[^/]+/||g' \
  | sed -E 's|desktop/src/main/kotlin/ru/mwar/extendedroutes/desktop/|desktop/|g; s|app/src/main/java/ru/mwar/extendedroutes/|app/|g' \
  | grep -vE '(Cannot infer type for this parameter|Not enough information to infer type argument|Run with --stacktrace|To honour the JVM settings)' \
  | awk '!seen[$0]++' \
  | head -n 30 || true)"

if [[ -z "$COMPACT_ERRORS" ]]; then
  COMPACT_ERRORS="$(grep -vE '(^$|Run with --stacktrace|Run with --info|To honour the JVM settings|Daemon will be stopped|For more on this|> Task .* (SKIPPED|NO-SOURCE|UP-TO-DATE))' "$LOG_FILE" \
    | sed -E 's|file:///home/runner/work/[^/]+/[^/]+/||g; s|/home/runner/work/[^/]+/[^/]+/||g' \
    | tail -n 25 || true)"
fi

echo ""
echo "================ КРАТКАЯ СВОДКА ОШИБКИ (КОПИРУЙТЕ ЭТОТ БЛОК) ================"
echo "Шаг: $STEP_NAME (код выхода: $EXIT_CODE)"
if [[ -n "$FAILED_TASKS" ]]; then
  echo "$FAILED_TASKS"
fi
echo "-----------------------------------------------------------------------------"
echo "$COMPACT_ERRORS"
echo "============================================================================="

if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  {
    echo "### ❌ Ошибка: $STEP_NAME"
    if [[ -n "$FAILED_TASKS" ]]; then
      printf '\x60%s\x60\n' "$FAILED_TASKS"
    fi
    printf '%s\n' '```text'
    printf '%s\n' "$COMPACT_ERRORS"
    printf '%s\n' '```'
  } >> "$GITHUB_STEP_SUMMARY"
fi

exit $EXIT_CODE
