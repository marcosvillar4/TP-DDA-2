# ADR-001: Patrón State para el ciclo de vida de Pedido y Usuario

- **Estado:** Aceptado
- **Fecha:** 2026-12-11
- **Módulos afectados:** `pedidos`, `Seguridad`, `config`

---

## 1. Contexto
LogiRed gestiona dos entidades centrales con máquinas de estados estrictas cuyas transiciones inválidas deben rechazarse explícitamente (en especial con **HTTP `409 Conflict`** para `Pedido`):
1. **`Pedido` (8 estados):** `CREADO`, `LISTO_PARA_RETIRAR`, `CON_TRANSPORTISTA`, `ASIGNADO`, `RETIRADO`, `EN_CAMINO`, `ENTREGADO` y `CANCELADO`. Además, existen dos flujos de envío (`LOGIRED` con repartidor propio y `EXTERNO` con transportista SOAP), donde solo ciertas transiciones son legales desde cada estado y los estados finales (`ENTREGADO`, `CANCELADO`) no admiten ninguna mutación posterior.
2. **`Usuario` (4 estados):** `EN_EVALUACION`, `VALIDADO`, `BLOQUEADO` y `RECHAZADO`, gobernando qué cuentas pueden aprobarse, rechazarse, bloquearse (incluyendo bloqueo automático tras 5 intentos fallidos de login) o desbloquearse.

Si las reglas de transición se dispersaran en múltiples `if`/`switch` dentro de servicios y controladores, sería fácil introducir inconsistencias (por ejemplo, cancelar un pedido ya entregado o volver a descontar/restituir stock dos veces).

---

## 2. Decisión
Aplicar el **patrón State** en ambos dominios:
- **En `Pedido`:** definir la interfaz `IEstadoPedido` con un método por transición de negocio (con comportamiento por defecto que lanza `TransicionInvalidaPedidoException`), una clase `@Component` concreta por cada uno de los 8 estados (`EstadoCreado`, `EstadoListoParaRetirar`, `EstadoConTransportista`, `EstadoAsignado`, `EstadoRetirado`, `EstadoEnCamino`, `EstadoEntregado`, `EstadoCancelado`) y un resolvedor central `ResolverEstadoPedido`.
- **En `Usuario`:** definir `IEstadoUsuario`, 4 implementaciones concretas (`EstadoEnEvaluacion`, `EstadoValidado`, `EstadoBloqueado`, `EstadoRechazado`) y `ResolverEstadoUsuario`, lanzando `TransicionInvalidaException` ante cambios no permitidos.
- **Mapeo HTTP:** `GlobalExceptionHandler` traduce `TransicionInvalidaPedidoException` a **HTTP `409 Conflict`** en formato RFC 9457 (`ProblemDetails`), garantizando semántica REST clara ante cualquier transición inválida.

---

## 3. Alternativas descartadas

| Alternativa | Por qué se descartó |
| :--- | :--- |
| **`switch` / `if-else` centralizado en `ServicioDePedidosImpl`** | Crece linealmente con cada nuevo estado o transición (como ocurrió al sumar `CON_TRANSPORTISTA` para envíos SOAP), viola el principio Open/Closed y dificulta auditar qué transiciones son válidas desde cada estado. |
| **Lógica de transición dentro del `enum EstadoPedido`** | Acoplaría la entidad de persistencia (`dato`) a excepciones, colaboradores o reglas de negocio (`negocio`), mezclando capas y complicando las pruebas unitarias aisladas. |
| **Motor externo (Spring Statemachine)** | Introduce configuración pesada y complejidad innecesaria para máquinas de 4 y 8 estados que además requieren control transaccional explícito con `SELECT ... FOR UPDATE` en JPA. |

---

## 4. Consecuencias
- **Positivas:**
  - Agregar el estado `CON_TRANSPORTISTA` (integración SOAP) requirió solo una nueva clase `EstadoConTransportista` y actualizar `EstadoCreado`/`ResolverEstadoPedido`, sin romper el resto de los estados.
  - Cada clase de estado es pequeña, cohesiva y trivial de probar unitariamente.
  - Los estados finales (`EstadoEntregado`, `EstadoCancelado`) heredan el rechazo por defecto en todas las transiciones (`409 Conflict`).
- **Trade-offs:**
  - Mayor cantidad de clases pequeñas (10 en `pedidos/negocio/state` y 6 en `Seguridad/negocio/State`), mitigada mediante nombres uniformes y un `Resolver*` inyectado por Spring.

---

## 5. Implementación y verificación en código
- **Producción:**
  - `DA2Back/src/main/java/com/example/DA2Back/pedidos/negocio/state/IEstadoPedido.java`
  - `DA2Back/src/main/java/com/example/DA2Back/pedidos/negocio/state/ResolverEstadoPedido.java`
  - `DA2Back/src/main/java/com/example/DA2Back/pedidos/negocio/state/Estado*.java` (8 clases)
  - `DA2Back/src/main/java/com/example/DA2Back/Seguridad/negocio/State/IEstadoUsuario.java` y 4 estados concretos + `ResolverEstadoUsuario.java`
  - `DA2Back/src/main/java/com/example/DA2Back/config/GlobalExceptionHandler.java` (`TransicionInvalidaPedidoException` → `409 Conflict`)
- **Pruebas automatizadas:**
  - `DA2Back/src/test/java/com/example/DA2Back/pedidos/EstadoPedidoTransicionesTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/Seguridad/EstadoUsuarioTransicionesTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/integration/LogiRedIntegrationTest.java` (doble cancelación → `409`)
  - `DA2Back/src/test/java/com/example/DA2Back/integration/RepartidorCicloEntregaIntegrationTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/integration/PedidoStockIntegrationTest.java`
