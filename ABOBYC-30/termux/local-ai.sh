#!/data/data/com.termux/files/usr/bin/bash
# Локальный ИИ на телефоне: llama.cpp + маленькая русскоязычная модель Qwen2.5.
# Нужно ~2 ГБ места и 4+ ГБ ОЗУ. Запуск сервера: bash local-ai.sh start
# ABOBYC сам найдёт сервер на http://127.0.0.1:8080 (Профиль -> Настройки -> ИИ -> Локальный ИИ).
set -e
DIR="$HOME/abobyc-ai"
MODEL="$DIR/qwen2.5-1.5b-instruct-q4_k_m.gguf"
MURL="https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf"
mkdir -p "$DIR"
if [ "$1" != "start" ]; then
  pkg update -y
  pkg install -y llama-cpp curl
  if [ ! -f "$MODEL" ]; then
    echo "Скачиваю модель (~1 ГБ)..."
    curl -L --fail --progress-bar -C - "$MURL" -o "$MODEL"
  fi
  echo "Установлено. Запуск: bash $0 start"
fi
if [ "$1" = "start" ] || [ "$1" = "" ]; then
  termux-wake-lock 2>/dev/null || true
  echo "Запускаю сервер на 127.0.0.1:8080. Не закрывайте Termux (оставьте в фоне)."
  exec llama-server -m "$MODEL" --host 127.0.0.1 --port 8080 -c 4096 -t 4 --alias local
fi
