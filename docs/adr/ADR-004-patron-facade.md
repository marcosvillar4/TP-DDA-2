# ADR-004: Patrón Facade como puerta única de orquestación en Pedidos y Seguridad

- **Estado:** Aceptado
- **Fecha:** 2026-12-11
- **Módulos afectados:** `pedidos`, `Seguridad`, `cotizacion`, `inventario`, `notificacion`, `transportista`, `mensajeria`

---

## 1. Contexto
Una operación aparentemente simple para el cliente REST —como crear un pedido (`POST /api/pedidos`), marcarlo listo para retirar o iniciar sesión (`POST /auth/login`)— coordina numerosos subsistemas internos:
- **Crear un pedido** requiere: validar alcance y propiedad (`AccesoPedidos`), verificar depósito y productos, bloquear y descontar stock atómicamente (`ItemInventarioRepository` + `IInventario`), cotizar el envío (`ServicioDeCotizacion`), persistir pedido e historial (`PedidosRepository`, `HistorialEstadoPedidoRepository`), y disparar alertas de stock mínimo o notificaciones (`NotificacionService`).
- **Avanzar el ciclo de un pedido** involucra además la máquina de estados (`ResolverEstadoPedido`), disponibilidad/estado del repartidor (`RepartidorRepository`), integración con transportistas externos SOAP (`ServicioDeTransportistas`) y publicación de eventos para ActiveMQ (`ApplicationEventPublisher`).
- **Autenticarse** coordina `AuthenticationManager`, `ControlIntentosLoginService` (protección contra fuerza bruta / HTTP 429), `JwtService` y `RefreshTokenService`.

Exponer esa complejidad a los controladores REST o a otros módulos (como `RepartidorService` o el consumidor JMS `AsignadorAutomaticoPedidos`) produciría duplicación de reglas y riesgos de inconsistencia transaccional.

---

## 2. Decisión
Implementar servicios de dominio con rol de **Facade** tras interfaces de contrato claras:
- **`ServicioDePedidos` / `ServicioDePedidosImpl`:** es la **única puerta de entrada transaccional** para consultar y mutar un `Pedido`. Tanto `PedidosRestController`, como `RepartidorService` (operaciones del repartidor) y `AsignadorAutomaticoPedidos` (consumidor ActiveMQ) invocan esta fachada, garantizando que todas las reglas (State, locks, stock, historial, notificaciones y eventos) se apliquen de manera uniforme.
- **`IAuthService` / `AuthServiceImpl`:** encapsula en tres operaciones simples (`registrar`, `login`, `refrescar`, `logout`) la interacción entre Spring Security, control de intentos fallidos, emisión de JWT y ciclo de vida de refresh tokens.
- **`ServicioDeCotizacion` y `ServicioDeRutas`:** ocultan tras una fachada simple la resolución de direcciones, el proveedor de mapas (`ServicioMapas`), la estimación de respaldo y el cálculo de tarifas (`CalculadoraTarifa`).

---

## 3. Alternativas descartadas

| Alternativa | Por qué se descartó |
| :--- | :--- |
| **Orquestación directa en los controladores REST (`PedidosRestController`, `AuthController`)** | Dejaría controladores "gordos" imposibles de reutilizar desde el consumidor JMS (`AsignadorAutomaticoPedidos`) o desde `RepartidorService`, y rompería la atomicidad `@Transactional` al repartir llamadas en la capa web. |
| **Permitir que cada módulo modifique `Pedido` directamente vía `PedidosRepository`** | Permitiría saltear el patrón State, omitir registros de `HistorialEstadoPedido`, no liberar repartidores o olvidar la restitución de stock al cancelar. |
| **Microservicios separados desde el inicio para cada agregado** | Complejidad operacional desproporcionada para el alcance del TP, añadiendo transacciones distribuidas en lugar de una frontera transaccional ACID clara en un monolito modular. |

---

## 4. Consecuencias
- **Positivas:**
  - Los controladores REST se mantienen delgados (validación HTTP, cabeceras `Idempotency-Key`/`ETag` y delegación directa).
  - Un único lugar controla las fronteras `@Transactional` y los invariantes de negocio.
  - Consumidores asincrónicos (ActiveMQ) y síncronos (HTTP) comparten exactamente las mismas validaciones.
- **Trade-offs:**
  - `ServicioDePedidosImpl` concentra un número elevado de colaboradores inyectados (14 dependencias); se mantiene bajo control delegando responsabilidades específicas a componentes enfocados (`ResolverEstadoPedido`, `AccesoPedidos`, `EtagPedido`, `ServicioDeCotizacion`, `ServicioDeTransportistas`).

---

## 5. Implementación y verificación en código
- **Producción:**
  - `DA2Back/src/main/java/com/example/DA2Back/pedidos/negocio/ServicioDePedidos.java` y `ServicioDePedidosImpl.java`
  - `DA2Back/src/main/java/com/example/DA2Back/Seguridad/negocio/IAuthService.java` y `AuthServiceImpl.java`
  - `DA2Back/src/main/java/com/example/DA2Back/cotizacion/negocio/ServicioDeCotizacion.java`
  - `DA2Back/src/main/java/com/example/DA2Back/ruteo/negocio/ServicioDeRutas.java`
- **Pruebas automatizadas:**
  - `DA2Back/src/test/java/com/example/DA2Back/service/ServicioDePedidosImplTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/pedidos/ServicioDePedidosImplFlujoTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/integration/PedidoStockIntegrationTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/Seguridad/negocio/AuthServiceConcurrenciaTest.java`
