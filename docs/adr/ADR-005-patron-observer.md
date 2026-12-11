# ADR-005: Patrón Observer mediante eventos de dominio post-commit hacia ActiveMQ

- **Estado:** Aceptado
- **Fecha:** 2026-12-11
- **Módulos afectados:** `pedidos`, `mensajeria`

---

## 1. Contexto
Cuando un comercio o depósito marca un pedido como `LISTO_PARA_RETIRAR`, el sistema debe iniciar la asignación asincrónica de un repartidor a través de la cola ActiveMQ `logired.pedidos.listos`. Sin embargo:
- `ServicioDePedidosImpl` no debe acoplarse directamente a `JmsTemplate` ni al transporte de mensajería (además, los tests unitarios y de integración sin broker deben poder ejecutarse con `app.mensajeria.habilitada=false`).
- Publicar el mensaje en ActiveMQ **antes** de que la transacción de base de datos haga `COMMIT` genera una condición de carrera clásica: el consumidor (`AsignadorAutomaticoPedidos`) puede recibir el `pedidoId` cuando el pedido todavía figura en estado `CREADO` en MySQL, o peor, recibir un mensaje de una transacción que luego hizo rollback.

---

## 2. Decisión
Aplicar el **patrón Observer** utilizando el bus de eventos de Spring (`ApplicationEventPublisher` + `@TransactionalEventListener`):
1. **Sujeto / Publicador de dominio:** al completar la transición a `LISTO_PARA_RETIRAR`, `ServicioDePedidosImpl` emite el evento inmutable `PedidoListoParaRetirarEvent(pedidoId)` vía `eventPublisher.publishEvent(...)`.
2. **Observador desacoplado:** `PublicadorPedidosListos` (activo condicionalmente cuando `app.mensajeria.habilitada=true`) escucha el evento con `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)` y recién entonces envía el mensaje a la cola `logired.pedidos.listos` en ActiveMQ.
3. **Procesamiento asincrónico resiliente:** `AsignadorAutomaticoPedidos` (`@JmsListener`) consume la cola de manera idempotente (descarta pedidos ya asignados o cancelados); si no hay repartidor disponible lanza `SinRepartidorDisponibleException`, activando el rollback JMS, los reintentos configurados (10 cada 2 s) y finalmente el envío a `ActiveMQ.DLQ`.

---

## 3. Alternativas descartadas

| Alternativa | Por qué se descartó |
| :--- | :--- |
| **Llamar a `JmsTemplate.convertAndSend(...)` directamente dentro de `ServicioDePedidosImpl`** | Acopla el núcleo de pedidos al broker JMS, provoca carreras de lectura antes del commit JPA y puede dejar mensajes fantasma en la cola si la transacción hace rollback. |
| **Invocar sincrónicamente la búsqueda y asignación de repartidor en el mismo request HTTP** | Bloquea al usuario si no hay repartidores disponibles en ese instante, impide reintentos desacoplados con DLQ y acopla `pedidos` directamente al algoritmo de asignación automática. |
| **Polling periódico con `@Scheduled` sobre la tabla `pedidos`** | Introduce latencia innecesaria en la asignación, carga constante sobre MySQL y no satisface el requerimiento arquitectónico de mensajería asincrónica con broker y DLQ. |

---

## 4. Consecuencias
- **Positivas:**
  - Desacople total entre el módulo `pedidos` y la infraestructura JMS (`mensajeria`).
  - El consumidor nunca observa un estado no confirmado en base de datos.
  - Si el broker está momentáneamente caído, el error de publicación se registra sin revertir la operación del usuario ni dejar el pedido inconsistente (puede asignarse manualmente).
- **Trade-offs (límite conocido documentado en `DA2Back/RESILIENCIA.md`):**
  - La publicación `AFTER_COMMIT` es *best effort*: si el broker cae justo al momento del commit, el pedido queda `LISTO_PARA_RETIRAR` en MySQL pero el mensaje no llega a encolarse. Como evolución futura se contempla el patrón **Transactional Outbox**.

---

## 5. Implementación y verificación en código
- **Producción:**
  - `DA2Back/src/main/java/com/example/DA2Back/pedidos/negocio/evento/PedidoListoParaRetirarEvent.java`
  - `DA2Back/src/main/java/com/example/DA2Back/pedidos/negocio/ServicioDePedidosImpl.java` (`eventPublisher.publishEvent`)
  - `DA2Back/src/main/java/com/example/DA2Back/mensajeria/negocio/PublicadorPedidosListos.java`
  - `DA2Back/src/main/java/com/example/DA2Back/mensajeria/negocio/AsignadorAutomaticoPedidos.java`
- **Pruebas automatizadas:**
  - `DA2Back/src/test/java/com/example/DA2Back/mensajeria/MensajeriaPedidosUnitTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/integration/PedidoAsignacionAsincronaIntegrationTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/resiliencia/MensajeriaResilienciaIT.java` (duplicados, DLQ, reproceso y caída/recuperación con ActiveMQ 6.1.7 + MySQL 8.4 reales)
