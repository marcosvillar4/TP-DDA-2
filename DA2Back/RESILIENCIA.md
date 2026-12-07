# Resiliencia de la API (Criterios de Testing, Eje C)

## 1. Idempotency-Key — `POST /api/pedidos`

```bash
curl -X POST localhost:8081/api/pedidos -H "Authorization: Bearer $T" \
  -H 'Idempotency-Key: 6f1c2e7a-0b4d-4e0a-9c55-3b1d2a7e9f10' -H 'Content-Type: application/json' \
  -d '{"depositoId":1,"direccionDestino":"Av. Rivadavia 5000"}'
```

| Caso | Resultado |
|---|---|
| Primera vez | `201`, `Location`, `ETag` |
| Misma clave + mismo cuerpo | `201` con **la misma respuesta**, cabecera `Idempotent-Replayed: true`, **no** se crea otro pedido |
| Misma clave + cuerpo distinto | `422` (`type: urn:logired:problem:idempotency-key-reuse`) |
| Clave inválida (vacía, con espacios, >255) | `400` |
| La creación falla (stock, validación…) | rollback del pedido **y** de la clave: se puede reintentar con la misma clave |
| Sin cabecera | comportamiento de siempre |

**Cómo se garantiza "una sola vez"**: tabla `idempotency_keys` con índice único `(usuario_id, clave)`. El registro de la clave y la
creación del pedido van en **una única transacción**; si dos requests llegan a la vez, el segundo espera al primero en el
índice único y recibe el duplicado. No hay estado "en proceso" que pueda quedar colgado. La clave es por usuario y vence a las
24 h (`app.idempotencia.ttl-horas`). La repetición responde por el mismo camino que la primera ejecución (lee el pedido
persistido), por eso el cuerpo es idéntico.

## 2. ETag + If-Match → 412

- Toda representación de pedido (`GET /api/pedidos/{id}`, `POST`, transiciones) trae `ETag`.
- Las transiciones (`listo-para-retirar`, `con-transportista`, `enviado`, `asignar`, `retirar`, `iniciar-viaje`, `entregar`,
  `cancelar`) aceptan `If-Match`:

```bash
ETAG=$(curl -si localhost:8081/api/pedidos/7 -H "Authorization: Bearer $T" | awk -F': ' 'tolower($1)=="etag"{print $2}' | tr -d '\r')
curl -X DELETE localhost:8081/api/pedidos/7/cancelar -H "Authorization: Bearer $T" -H "If-Match: $ETAG"
```

| Caso | Resultado |
|---|---|
| `If-Match` = ETag vigente | transición aplicada, `200` + ETag nuevo |
| `If-Match` desactualizado | `412 Precondition Failed`, **no se modifica nada** |
| `If-Match: *` / sin `If-Match` | se aplica (sin precondición, compatible con clientes actuales) |

La precondición se evalúa **con el pedido bloqueado** (`SELECT … FOR UPDATE`) y antes de la transición: no hay ventana entre el
chequeo y la escritura, y el 412 tiene prioridad sobre el 409 de transición inválida. El ETag es un validador fuerte derivado de
`id + estado + repartidor + transportista + código de seguimiento` (no requiere columna de versión).

## 3. Problem Details (RFC 9457)

Todos los errores son `application/problem+json` con `type`, `title`, `status`, `detail`, `instance`. Se conservan `timestamp`,
`error` y `message` como extensiones para no romper al frontend. Cubre 400/401/403/404/405/409/412/422/429/5xx, incluidos los 401/403
generados en la capa de seguridad. Los 5xx devuelven un mensaje genérico (el detalle va al log).

## 4. Pruebas

| Clase | Qué prueba | Infra | Corre en |
|---|---|---|---|
| `ApiResilienciaHttpIntegrationTest` | idempotencia, ETag/412, Problem Details vía MockMvc | H2 | `mvn verify` |
| `EtagPedidoTest`, `ServicioIdempotenciaTest`, `ProblemDetailsTest`, `GlobalExceptionHandlerProblemDetailsTest`, `ProblemaAccessDeniedHandlerTest` | unitarias | — | `mvn verify` |
| `ApiMySqlResilienciaIT` | 6 POST simultáneos con la misma clave → 1 pedido; 2 cancelaciones simultáneas con el mismo ETag → 200 + 412 | **MySQL real** | `-Dtest='*ResilienciaIT'` |
| `MensajeriaResilienciaIT` | mensaje duplicado, DLQ (inválido / falla N veces) y reproceso, caída y recuperación del broker | **MySQL + ActiveMQ reales** | `-Dtest='*ResilienciaIT'` |

Las `*IT` requieren Docker y se saltean solas si no hay. Imágenes: `mysql:8.4` y `apache/activemq-classic:6.1.7` (las de `docker-compose.yml`).

## 5. Límites conocidos

- **Publicación con el broker caído**: `PublicadorPedidosListos` es *best effort* post-commit. Si el broker está caído en el momento de
  `listo-para-retirar`, la operación del usuario **no falla ni queda inconsistente** (el pedido queda `LISTO_PARA_RETIRAR` y se puede asignar
  a mano), pero el mensaje **no se encola**. Los mensajes ya encolados sí sobreviven (store persistente). Garantía total = patrón Outbox
  (o un barrido periódico de pedidos `LISTO_PARA_RETIRAR` sin repartidor).
- El ETag es de estado: dos cambios que dejen el mismo estado/repartidor no se distinguen (no existen hoy ediciones de otros campos del pedido).
- Con 3+ requests simultáneos con la misma clave, InnoDB puede abortar a un perdedor por deadlock → `409` reintentable (el reintento recibe la repetición).
