
@echo off
setlocal

REM Configuracion
set "API_URL=http://localhost:8081"
set "ZAP_TARGET=http://host.docker.internal:8081"
set "SEED_PASSWORD=admin123"
set "ZAP_MINUTOS=10"
set "ZAP_IMAGE=ghcr.io/zaproxy/zaproxy:stable"

echo.
echo [1/4] Obteniendo JWT del administrador...

curl.exe -fsS -X POST "%API_URL%/auth/login" ^
  -H "Content-Type: application/json" ^
  -d "{\"email\":\"admin@da2back.com\",\"password\":\"%SEED_PASSWORD%\"}" ^
  -o zap-login.json

if errorlevel 1 (
    echo ERROR: No se pudo iniciar sesion.
    exit /b 1
)

for /f "delims=" %%T in ('python -c "import json; print(json.load(open('zap-login.json', encoding='utf-8'))['token'])"') do set "TOKEN=%%T"

del zap-login.json

if not defined TOKEN (
    echo ERROR: No se pudo obtener el token.
    exit /b 1
)

echo JWT obtenido correctamente.

echo.
echo [2/4] Preparando directorio de reportes...

if not exist zap\reportes mkdir zap\reportes

echo.
echo [3/4] Ejecutando OWASP ZAP - Escaneo activo autenticado...
echo Puede tardar hasta %ZAP_MINUTOS% minutos.

docker run --rm -t ^
  -v "%cd%\zap:/zap/wrk:rw" ^
  "%ZAP_IMAGE%" ^
  zap-full-scan.py -t "%ZAP_TARGET%" -m %ZAP_MINUTOS% ^
  -c baseline.conf ^
  -r reportes/zap-activo-autenticado.html ^
  -J reportes/zap-activo-autenticado.json -I ^
  -z "-config replacer.full_list(0).description=auth -config replacer.full_list(0).enabled=true -config replacer.full_list(0).matchtype=REQ_HEADER -config replacer.full_list(0).matchstring=Authorization -config replacer.full_list(0).replacement=Bearer %TOKEN%"

if errorlevel 1 (
    echo ERROR: El escaneo de ZAP fallo.
    exit /b 1
)

echo.
echo [4/4] Escaneo finalizado.
echo Reportes generados:
echo zap\reportes\zap-activo-autenticado.html
echo zap\reportes\zap-activo-autenticado.json

endlocal
