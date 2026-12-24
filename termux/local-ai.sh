#!/data/data/com.termux/files/usr/bin/bash
# Локальный ИИ для ABOBYC: llama.cpp + небольшая модель Qwen2.5 прямо на телефоне.
# Команды:  bash local-ai.sh            установить (если нужно) и запустить
#           bash local-ai.sh install    только установить
#           bash local-ai.sh start      запустить в фоне
#           bash local-ai.sh stop       остановить
#           bash local-ai.sh status     работает ли
#           bash local-ai.sh log        последние строки журнала
# В ABOBYC: Профиль -> Настройки -> ИИ -> Локальный ИИ -> «Проверить локальный ИИ».
DIR="$HOME/abobyc-ai"
LOG="$DIR/server.log"
PORT=8080
mkdir -p "$DIR"

MEM=$(awk '/MemTotal/ {print int($2/1024)}' /proc/meminfo 2>/dev/null || echo 4000)
if [ "$MEM" -lt 3000 ]; then
  MODEL="$DIR/qwen2.5-0.5b-instruct-q4_k_m.gguf"
  MURL="https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
  MINSIZE=300000000
else
  MODEL="$DIR/qwen2.5-1.5b-instruct-q4_k_m.gguf"
  MURL="https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf"
  MINSIZE=800000000
fi

is_up() { curl -s -m 2 "http://127.0.0.1:$PORT/health" 2>/dev/null | grep -q ok; }

install_all() {
  echo "== Установка (ОЗУ: ${MEM} МБ) =="
  export DEBIAN_FRONTEND=noninteractive
  pkg update -y -o Dpkg::Options::="--force-confold" || echo "(pkg update не удался, продолжаю)"
  pkg install -y -o Dpkg::Options::="--force-confold" llama-cpp curl || {
    echo "Не удалось установить llama-cpp. Выполните termux-change-repo, выберите другое зеркало и повторите."
    exit 1
  }
  if [ ! -s "$MODEL" ] || [ "$(stat -c %s "$MODEL" 2>/dev/null || echo 0)" -lt "$MINSIZE" ]; then
    echo "Скачиваю модель, можно прервать и повторить: докачает с того же места."
    curl -L --fail --retry 5 --retry-delay 3 --progress-bar -C - "$MURL" -o "$MODEL" || {
      echo "Не удалось скачать модель. Проверьте интернет или VPN и повторите."
      exit 1
    }
  fi
  echo "Установлено."
}

start_srv() {
  command -v llama-server >/dev/null 2>&1 || { echo "llama-server не найден. Выполните: bash $0 install"; exit 1; }
  [ -s "$MODEL" ] || { echo "Модель не найдена. Выполните: bash $0 install"; exit 1; }
  if is_up; then echo "Сервер уже работает."; return; fi
  termux-wake-lock 2>/dev/null || true
  THREADS=$(nproc 2>/dev/null || echo 4)
  [ "$THREADS" -gt 4 ] && THREADS=4
  nohup llama-server -m "$MODEL" --host 127.0.0.1 --port "$PORT" -c 4096 -t "$THREADS" --alias local > "$LOG" 2>&1 &
  echo "Запускаю. Загрузка модели занимает 20–90 секунд..."
  for i in $(seq 1 60); do
    sleep 2
    if is_up; then
      echo "Готово: сервер работает на 127.0.0.1:$PORT. Termux можно свернуть."
      return
    fi
    if ! pgrep -f llama-server >/dev/null 2>&1; then
      echo "Сервер завершился. Последние строки журнала:"
      tail -n 15 "$LOG"
      exit 1
    fi
  done
  echo "Модель ещё загружается. Проверьте позже: bash $0 status"
}

case "$1" in
  install) install_all ;;
  start) start_srv ;;
  stop) pkill -f llama-server && echo "Остановлен." || echo "Не запущен." ;;
  status) if is_up; then echo "Работает: 127.0.0.1:$PORT"; else echo "Не работает (bash $0 start)"; fi ;;
  log) tail -n 30 "$LOG" ;;
  *) install_all; start_srv ;;
esac
