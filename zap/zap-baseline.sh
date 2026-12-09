#!/usr/bin/env bash
# OWASP ZAP baseline (escaneo pasivo) contra el stack local de LogiRed.
# Requisitos: Docker y el stack levantado (docker compose up -d --build --wait).
# Uso: ./zap/zap-baseline.sh            -> reportes en ./zap/reportes
# Salida: 0 = sin alertas; 2 = solo warnings (aceptable); 1 = falla (alertas FAIL/High).
set -u
cd "$(dirname "$0")/.."
mkdir -p zap/reportes && chmod 777 zap/reportes
IMAGEN="${ZAP_IMAGE:-ghcr.io/zaproxy/zaproxy:stable}"
rc_total=0
escanear() {  # $1 = nombre, $2 = URL
  docker run --rm --network host -v "$PWD/zap:/zap/wrk:rw" "$IMAGEN" \
    zap-baseline.py -t "$2" -c baseline.conf -r "reportes/zap-baseline-$1.html" \
    -J "reportes/zap-baseline-$1.json" -I
  rc=$?
  echo "ZAP baseline $1 -> codigo $rc"
  [ "$rc" -eq 1 ] && rc_total=1
}
escanear frontend "${FRONT_URL:-http://localhost:3000}"
escanear api "${API_URL:-http://localhost:8081}"
exit "$rc_total"
