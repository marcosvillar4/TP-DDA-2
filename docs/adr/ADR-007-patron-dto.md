# ADR-007: Patrón DTO para contratos REST, prevención de Mass Assignment y RFC 9457

- **Estado:** Aceptado
- **Fecha:** 2026-12-11
- **Módulos afectados:** Todos los paquetes `*/dto/`, `comercio/comercioDTOs/`, `*/presentacion/`, `config/ProblemDetails.java`

---

## 1. Contexto
La API REST de LogiRed intercambia datos sensibles y agregados JPA con relaciones bidireccionales (`Pedido ↔ DetallePedido`, `Comercio ↔ Producto ↔ ItemInventario`, `Usuario` con hash BCrypt). Exponer directamente las entidades `@Entity` en los controladores genera cuatro problemas graves señalados en los criterios de seguridad (`SEC-D02`, `B5`, `D6`):
1. **Fuga de propiedades privadas (OWASP API3):** riesgo de serializar `password`, hashes o datos internos no requeridos por la pantalla.
2. **Mass Assignment (OWASP API6 / B5):** un cliente malicioso podría enviar campos protegidos en el JSON (`rol: "ADMIN"`, `estado: "VALIDADO"`, `costoEnvio: 0.01`, `id: 999999`, `repartidorId: 1`) y persistir cambios no autorizados.
3. **Acoplamiento de contrato y errores de serialización:** `LazyInitializationException` o recursión infinita en Jackson al serializar relaciones JPA.
4. **Inconsistencia en errores HTTP:** necesidad de respuestas uniformes sin stack traces.

---

## 2. Decisión
Adoptar el **patrón DTO** de forma estricta en toda la frontera HTTP (entrada y salida), sin exponer jamás una entidad `@Entity` directamente:
- **60 clases `*DTO.java`** separadas por intención (`CreateDTO`, `UpdateDTO`, `ResponseDTO`, `CambiarEstado*DTO`, `PagarPedidoDTO`, `CotizacionDTO`, `RutaDTO`, etc.) junto a mappers dedicados (`ProductoMapper`, `RepartidorMapper`, `UsuarioMapper`, etc.).
- **Registro polimórfico controlado:** `RegisterDTO` utiliza `@JsonTypeInfo` / `@JsonSubTypes` limitando la deserialización únicamente a `RegistroComercioDTO` (`COMERCIO`) y `RegistroRepartidorDTO` (`REPARTIDOR`), rechazando `ADMIN` desde el contrato JSON y aplicando validaciones Jakarta (`@Valid`, `@NotBlank`, `@Email`, `@Pattern`, `@PasswordNueva`).
- **Errores estandarizados:** `ProblemDetails` implementa **RFC 9457** (`application/problem+json` con `type`, `title`, `status`, `detail`, `instance` y extensiones compatibles con el frontend), garantizando que los 5xx nunca filtren stack traces ni detalles SQL.

---

## 3. Alternativas descartadas

| Alternativa | Por qué se descartó |
| :--- | :--- |
| **Exponer entidades JPA en los controladores usando `@JsonIgnore` / `@JsonProperty(WRITE_ONLY)`** | Frágil ante cambios de esquema: agregar una nueva columna a una entidad la expone por defecto en la API; además no previene *Mass Assignment* sobre campos que sí son serializables (como `estado`, `costoEnvio` o `comercioId`). |
| **Usar `@JsonView` sobre las mismas entidades JPA** | Sigue acoplando el modelo de persistencia al contrato JSON y obliga a mantener anotaciones de presentación dentro de la capa `dato`. |
| **Recibir y devolver `Map<String, Object>` genéricos** | Pierde seguridad de tipos, validaciones declarativas `@Valid` y autodocumentación del contrato REST. |

---

## 4. Consecuencias
- **Positivas:**
  - Cumplimiento verificado de `SEC-D02` (respuestas mínimas sin entidades JPA ni contraseñas) y `B5` (campos protegidos ignorados o rechazados con `400`).
  - La base de datos puede evolucionar (por ejemplo, al sumar columnas de cotización o envíos externos) sin romper clientes existentes.
  - Respuestas de error homogéneas en `400/401/403/404/409/412/422/429/500`.
- **Trade-offs:**
  - Requiere mantener clases DTO y mappers explícitos por módulo; se compensa con `record` de Java 17 y anotaciones Lombok para evitar código repetitivo.

---

## 5. Implementación y verificación en código
- **Producción:**
  - 60 clases `*DTO.java` en `DA2Back/src/main/java/com/example/DA2Back/*/dto/` y `comercio/comercioDTOs/`
  - `DA2Back/src/main/java/com/example/DA2Back/Seguridad/dto/RegisterDTO.java`
  - `DA2Back/src/main/java/com/example/DA2Back/config/ProblemDetails.java` y `GlobalExceptionHandler.java`
- **Pruebas automatizadas:**
  - `DA2Back/src/test/java/com/example/DA2Back/integration/AuditoriaSeguridadB2B5B6B9IntegrationTest.java` (pruebas explícitas de Mass Assignment en registro, creación de pedidos y actualización de productos)
  - `DA2Back/src/test/java/com/example/DA2Back/config/GlobalExceptionHandlerProblemDetailsTest.java` y `ProblemDetailsTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/service/ServicioDePedidosImplTest.java` (validación `SEC-D02` sobre `PedidoResponseDTO`)
