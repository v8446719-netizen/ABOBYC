#!/data/data/com.termux/files/usr/bin/bash
# Скачивает последнюю сборку ABOBYC из GitHub и открывает установку.
set -e
URL="https://github.com/v8446719-netizen/ABOBYC/releases/download/latest/ABOBYC.apk"
OUT="$HOME/ABOBYC.apk"
command -v curl >/dev/null || pkg install -y curl
echo "Скачиваю ABOBYC..."
curl -L --fail --progress-bar "$URL" -o "$OUT"
echo "Готово: $OUT ($(du -h "$OUT" | cut -f1))"
if [ -d "$HOME/storage/downloads" ]; then
  cp "$OUT" "$HOME/storage/downloads/ABOBYC.apk"
  echo "Копия: Загрузки/ABOBYC.apk"
fi
if command -v termux-open >/dev/null; then
  termux-open "$OUT" || echo "Откройте файл ABOBYC.apk из «Загрузок» вручную"
else
  echo "Установите пакет termux-tools или откройте APK из «Загрузок»"
fi
