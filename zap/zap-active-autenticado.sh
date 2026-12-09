#!/usr/bin/env bash
# OWASP ZAP escaneo ACTIVO autenticado contra la API (criterio Eje D).
# ATENCION: ataca de verdad. Ejecutar solo contra el stack de prueba y luego
# bajarlo con "docker compose down -v" (el escaneo crea y modifica datos).
set -eu
cd "$(dirname "$0")/.."
API_URL="${API_URL:-http://localhost:8081}"
PASSWORD="${SEED_PASSWORD:-admin123}"
mkdir -p zap/reportes && chmod 777 zap/reportes
TOKEN=$(curl -fsS -X POST "$API_URL/auth/login" -H 'Content-Type: application/json' \
  -d "{\"email\":\"admin@da2back.com\",\"password\":\"$PASSWORD\"}" | python3 -c 'import sys,json;print(json.load(sys.stdin)["token"])')
[ -n "$TOKEN" ] || { echo "No se pudo obtener el token"; exit 1; }
# El JWT dura 15 min: el escaneo debe terminar antes (ajustar -m si hace falta).
docker run --rm --network host -v "$PWD/zap:/zap/wrk:rw" "${ZAP_IMAGE:-ghcr.io/zaproxy/zaproxy:stable}" \
  zap-full-scan.py -t "$API_URL" -m "${ZAP_MINUTOS:-10}" -c baseline.conf \
  -r reportes/zap-activo-autenticado.html -J reportes/zap-activo-autenticado.json -I \
  -z "-config replacer.full_list(0).description=auth -config replacer.full_list(0).enabled=true -config replacer.full_list(0).matchtype=REQ_HEADER -config replacer.full_list(0).matchstring=Authorization -config replacer.full_list(0).replacement=Bearer\\ $TOKEN"
