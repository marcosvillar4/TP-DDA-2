# ADR-006: Patrón DAO / Repository con Spring Data JPA y bloqueos pesimistas

- **Estado:** Aceptado
- **Fecha:** 2026-12-11
- **Módulos afectados:** Todos los paquetes `*/dato/` (`Seguridad`, `comercio`, `deposito`, `inventario`, `producto`, `pedidos`, `repartidor`, `transportista`, `pago`, `notificacion`, `idempotencia`)

---

## 1. Contexto
LogiRed persiste 14 entidades relacionales en **MySQL 8.4** en ejecución real y **H2 en memoria** para las pruebas rápidas de integración. Además de las operaciones CRUD habituales, el dominio presenta puntos críticos de concurrencia y seguridad:
- Dos pedidos concurrentes por la última unidad de stock no pueden dejar cantidades negativas.
- Dos cancelaciones simultáneas (o con `If-Match`) no pueden restituir stock dos veces.
- El pago de un pedido, la asignación de un repartidor/transportista, la rotación de un refresh token y la modificación de credenciales requieren exclusión mutua a nivel de fila.
- Todas las consultas deben protegerse contra **SQL Injection** (`B6`).

---

## 2. Decisión
Encapsular el acceso a datos mediante el **patrón DAO / Repository** implementando 14 interfaces de **Spring Data JPA** (`JpaRepository`), ubicadas exclusivamente en la capa `*/dato/` de cada módulo de dominio:
- `UsuarioRepository`, `RefreshTokenRepository`, `ComercioRepository`, `DepositoRepository`, `ProductoRepository`, `InventarioRepository`, `ItemInventarioRepository`, `PedidosRepository`, `HistorialEstadoPedidoRepository`, `RepartidorRepository`, `TransportistaRepository`, `PagoRepository`, `NotificacionRepository` y `RegistroIdempotenciaRepository`.
- Utilizar exclusivamente **métodos derivados** y **`@Query` JPQL con parámetros enlazados (`:param`)**, prohibiendo concatenación de SQL.
- Aplicar **`@Lock(LockModeType.PESSIMISTIC_WRITE)`** (`SELECT ... FOR UPDATE`) en los 9 métodos críticos de contención: `ItemInventarioRepository`, `PedidosRepository`, `RepartidorRepository`, `TransportistaRepository`, `PagoRepository`, `UsuarioRepository` y `RefreshTokenRepository`.

---

## 3. Alternativas descartadas

| Alternativa | Por qué se descartó |
| :--- | :--- |
| **JDBC crudo / `JdbcTemplate` con SQL manual en cada servicio** | Aumenta drásticamente el código repetitivo (mapeo manual de `ResultSet`), eleva el riesgo de SQL Injection por concatenación y dificulta mantener compatibilidad simultánea entre MySQL 8.4 y H2. |
| **Inyectar `EntityManager` directamente en la capa de negocio** | Mezcla detalles de persistencia (JPQL, locks, flush) con reglas de dominio e impide mockear limpiamente el acceso a datos en tests unitarios con Mockito. |
| **Patrón Active Record (métodos `save()`/`find()` en las entidades)** | Acopla el modelo de dominio a la infraestructura de base de datos, complica el testing unitario puro y no se alinea con la arquitectura en capas de Spring Boot. |

---

## 4. Consecuencias
- **Positivas:**
  - Separación estricta entre `negocio` y `dato`: todos los servicios son testeables en milisegundos con mocks de repositorios (permitiendo 811 tests y 80% de mutation score en PIT).
  - Protección estructural contra SQL Injection verificada con pruebas negativas (`B6`).
  - Prevención verificada de sobreventa de stock, doble cancelación y doble cobro bajo concurrencia real en MySQL 8.4 (`PedidoStockIntegrationTest`, `ApiMySqlResilienciaIT`).
- **Trade-offs:**
  - Los bloqueos pesimistas pueden generar deadlocks ante ráfagas concurrentes sobre la misma fila en InnoDB (documentado en `DA2Back/RESILIENCIA.md`, donde se devuelve un `409` reintentable en lugar de corromper datos).

---

## 5. Implementación y verificación en código
- **Producción:**
  - 14 interfaces `*Repository.java` distribuidas en `DA2Back/src/main/java/com/example/DA2Back/*/dato/`
  - 9 consultas con `@Lock(LockModeType.PESSIMISTIC_WRITE)` en `ItemInventarioRepository`, `PedidosRepository`, `RepartidorRepository`, `TransportistaRepository`, `PagoRepository`, `UsuarioRepository` y `RefreshTokenRepository`
- **Pruebas automatizadas:**
  - `DA2Back/src/test/java/com/example/DA2Back/integration/PedidoStockIntegrationTest.java` (concurrencia de stock y cancelación)
  - `DA2Back/src/test/java/com/example/DA2Back/resiliencia/ApiMySqlResilienciaIT.java` (6 POST concurrentes y 2 cancelaciones con ETag sobre MySQL 8.4)
  - `DA2Back/src/test/java/com/example/DA2Back/integration/AuditoriaSeguridadB2B5B6B9IntegrationTest.java` (pruebas negativas SQLi)
