# Architecture Decision Records (ADRs) — LogiRed

Esta carpeta documenta las decisiones de arquitectura y los patrones de diseño aplicados en **LogiRed** (`DA2Back`), incluyendo el contexto, las alternativas descartadas, las consecuencias y las referencias verificables al código fuente y pruebas automatizadas en `main`.

## Índice de decisiones

| ID | Patrón / Decisión | Estado | Fecha | Implementación principal |
| :--- | :--- | :--- | :--- | :--- |
| [ADR-001](ADR-001-patron-state.md) | Patrón **State** en `Pedido` (8 estados, HTTP 409) y `Usuario` (4 estados) | Aceptado | 2026-12-11 | `pedidos/negocio/state/`, `Seguridad/negocio/State/` |
| [ADR-002](ADR-002-patron-strategy.md) | Patrón **Strategy** para perfiles por rol, proveedores de mapas, pasarela de pago y transportistas | Aceptado | 2026-12-11 | `Seguridad/negocio/StrategyPerfilAdmin/`, `mapas/`, `pago/negocio/`, `transportista/integracion/` |
| [ADR-003](ADR-003-patron-factory.md) | Patrón **Factory** para alta segura de usuarios y entidades de dominio asociadas | Aceptado | 2026-12-11 | `Seguridad/negocio/UsuarioFactory.java` |
| [ADR-004](ADR-004-patron-facade.md) | Patrón **Facade** como puerta única transaccional para orquestación de pedidos y seguridad | Aceptado | 2026-12-11 | `pedidos/negocio/ServicioDePedidosImpl.java`, `Seguridad/negocio/AuthServiceImpl.java` |
| [ADR-005](ADR-005-patron-observer.md) | Patrón **Observer** con eventos de dominio `AFTER_COMMIT` hacia ActiveMQ | Aceptado | 2026-12-11 | `pedidos/negocio/evento/PedidoListoParaRetirarEvent.java`, `mensajeria/negocio/PublicadorPedidosListos.java` |
| [ADR-006](ADR-006-patron-dao-repository.md) | Patrón **DAO / Repository** con Spring Data JPA y bloqueos pesimistas | Aceptado | 2026-12-11 | 14 interfaces `*Repository.java` en `*/dato/` |
| [ADR-007](ADR-007-patron-dto.md) | Patrón **DTO** para desacople de entidades JPA, prevención de Mass Assignment y RFC 9457 | Aceptado | 2026-12-11 | 60 `*DTO.java`, mappers por módulo y `config/ProblemDetails.java` |

## Convención utilizada
Cada ADR sigue el formato estándar: **Contexto → Decisión → Alternativas descartadas → Consecuencias (positivas y trade-offs) → Implementación y verificación en código**.
