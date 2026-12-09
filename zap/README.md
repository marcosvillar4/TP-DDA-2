# ZAP — escaneo de seguridad (Eje D)

| Archivo | Uso |
|---|---|
| `zap-baseline.sh` | Baseline pasivo sobre frontend (:3000) y API (:8081). Lo corre el job `zap-baseline` de CI. |
| `zap-active-autenticado.sh` | Escaneo activo autenticado con el JWT del ADMIN de demo. **Solo en el stack de prueba.** |
| `baseline.conf` | Reglas y justificaciones. Una regla pasada a `WARN` o `IGNORE` debe justificarse aqui. |
| `reportes/` | Salida HTML/JSON (ignorada por Git; en CI se sube como artefacto `zap-reportes`). |

Pasos: `docker compose up -d --build --wait` → `./zap/zap-baseline.sh` → `./zap/zap-active-autenticado.sh` → `docker compose down -v`.
Adjuntar los reportes a Teams y completar la tabla de alertas de la sección 6.2 de `docs/qa/Clase15_Grupo_LogiRed_Testing.md`.
El baseline sobre la API sin autenticar mide poco (casi todo responde 401): el valor real está en el escaneo activo autenticado.
