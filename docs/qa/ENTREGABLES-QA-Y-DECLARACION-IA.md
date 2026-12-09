> **⚠ Documento reemplazado (08/12/2026).** La versión entregable vigente es [`Clase15_Grupo_LogiRed_Testing.md`](Clase15_Grupo_LogiRed_Testing.md) (y su PDF). Esta versión queda como historial: sus cifras de k6 y Newman, los IDs `CP-xx` de la matriz y las severidades (Alta/Media) fueron corregidos en la nueva (ver nota de consistencia en 4.2).

# LogiRed — Entregables de Aseguramiento de Calidad (QA) y Declaración de IA

> **Proyecto:** DA2 – LogiRed (Sistema de Gestión Logística)  
> **Fecha de consolidación:** 7 de diciembre de 2026  
> **Base normativa:** *Criterios de Testing y Aseguramiento de Calidad* (Clase 15, Desarrollo de Aplicaciones II — UADE) y *Auditoría de Testing, Seguridad y Pendientes (27/11/2026)*.  
> **Fuentes reutilizadas (no duplicadas):** BRD del proyecto, Manual de Usuario existente, [`README.md`](../../README.md), [`DA2Back/RESILIENCIA.md`](../../DA2Back/RESILIENCIA.md), [`DA2Back/MENSAJERIA.md`](../../DA2Back/MENSAJERIA.md) y [`docs/seguridad/SEC-W04-W05.md`](../seguridad/SEC-W04-W05.md).

---

## 1. Plan y Estrategia de Testing

### 1.1 Alcance y arquitectura bajo prueba
El sistema **LogiRed** está compuesto por cinco servicios containerizados en [`docker-compose.yml`](../../docker-compose.yml):
- **`DA2Back`** (Java 17 / Spring Boot 4.1.3): API REST, seguridad JWT + Refresh Token, patrón State en pedidos/usuarios, cotización, ruteo, pagos, idempotencia (`Idempotency-Key`), control optimista (`ETag`/`If-Match`), errores RFC 9457 (`ProblemDetails`) y mensajería JMS.
- **`DA2Front`** (React 19 / Vite 8 / Nginx): SPA por rol (`ADMIN`, `COMERCIO`, `DEPOSITO`, `REPARTIDOR`) con `RoleGuard`, mapas Leaflet, gestión de sesión y headers de seguridad en Nginx (`CSP`, `X-Content-Type-Options`).
- **`transportista-legado`** (JAX-WS / SOAP): servicio legado de envíos externos (puerto `8090`, WSDL publicado), consumido desde `DA2Back` con timeout, reintentos acotados y *circuit breaker*.
- **`mysql:8.4`** y **`apache/activemq-classic:6.1.7`**: base relacional y broker JMS con store persistente (KahaDB) y cola de mensajes fallidos (`ActiveMQ.DLQ`).

### 1.2 Pirámide y tipos de pruebas
| Nivel | Herramienta | Alcance | Automatizado en CI |
|---|---|---|---|
| **Unitarias Backend** | JUnit 5 + Mockito | Servicios de negocio, validadores, patrones State/Strategy, tarifas, mapeadores, `CircuitBreaker`, `EtagPedido`, `ProblemDetails`, `ServicioIdempotencia`. | Sí (`backend`) |
| **Mutación (Dominio)** | PIT (`pitest-maven`) | Paquetes `com.example.DA2Back.*.negocio.*` (umbral ≥ 60%). | Sí (`mutation`) |
| **Integración HTTP/JPA** | SpringBootTest + MockMvc (H2) | Flujos de negocio, concurrencia de stock, `SEC-W01..W06`, `B2..B9`, `Idempotency-Key`, `ETag/412`, `ProblemDetails`. | Sí (`backend`) |
| **Integración SOAP** | JAX-WS + JUnit 5 | Contrato WSDL, cotización, alta de envío y simulación de fallas en `transportista-legado`. | Sí (local / Maven) |
| **Resiliencia con Contenedores** | Testcontainers (MySQL 8.4 + ActiveMQ 6.1.7) | `ApiMySqlResilienciaIT` (6 POST concurrentes, 2 cancelaciones con ETag) y `MensajeriaResilienciaIT` (duplicados, DLQ, reproceso, caída/recuperación de broker). | Sí (`resiliencia-testcontainers`) |
| **Seguridad en MySQL aislado** | `SecurityCriteriaMySqlIT` | `SEC-W04` (BCrypt y logs) y `SEC-W05` (snapshots SHA-256 sin mutación). | Opt-in local |
| **Frontend lógica/sesión** | `node --test` + ESLint | Validación de pagos, permisos de rutas, perfil, política de contraseñas, regresión de sesión concurrente. | Sí (`frontend`) |
| **Contrato / API en vivo** | Postman + Newman (`postman/`) | Colección versionada con casos positivos y negativos de todos los módulos contra el stack Docker. | Sí (`docker-smoke`) |
| **E2E de Navegador** | Playwright Chromium (`e2e/`) | 6 escenarios críticos en navegador real (`360px`/`768px`/`1280px` incluidos) contra `http://localhost:3000`. | Sí (`docker-smoke`) |
| **Carga / Rendimiento** | k6 (`perf/load.js`) | 50 VUs durante 5 min; umbrales `p(95) < 500 ms` y `error rate < 1%`. | Sí (`docker-smoke`) |
| **Seguridad estática / SCA** | Gitleaks + Trivy + SonarCloud | Secretos en historial (`fetch-depth: 0`), CVE en dependencias (`CRITICAL/HIGH`), Quality Gate. | Sí (`secrets-scan`, `dependency-scan`, `backend`) |

### 1.3 Criterios de entrada y salida
- **Entrada:** Build compilable, stack reproducible con `docker compose up --build`, seeds de desarrollo idempotentes (`AdminSeeder`, `DevDataSeeder`).
- **Salida (umbrales de cátedra):** 0 fallos en pruebas automatizadas, cobertura de negocio ≥ 80% líneas y ≥ 70% ramas, mutation score ≥ 60%, ≥ 5 escenarios E2E en CI, ≥ 40% de casos negativos/borde, 0 CVE `CRITICAL/HIGH` sin mitigación, 0 secretos reales en historial Git, k6 `p(95) < 500 ms` y `error rate < 1%`, 3 corridas consecutivas idénticas (0 flaky).

---

## 2. Matriz de Trazabilidad (HU → Criterio → Caso → Test → Evidencia)

| ID HU | Historia de Usuario (resumen del BRD) | Prioridad MoSCoW | Criterio Gherkin resumido | Casos de prueba | Test automatizado / suite | Estado | Evidencia | Defecto |
|---|---|---|---|---|---|---|---|---|
| **HU-01** | Autenticación, bloqueo por fuerza bruta y vigencia de sesión | Must | Dado un usuario válido, al fallar 5 logins recibe `429` + `Retry-After` y queda `BLOQUEADO`; al loguear bien recibe JWT `iss=logired-api` con vigencia ≤ 15 min. | CP-01, CP-02, CP-03, CP-04 | `SecW01BloqueoPorIntentosFallidosIntegrationTest`, `SecW02TokenAccesoIntegrationTest`, `JwtServiceTest`, `E2E-01` | Aprobado | Surefire + Playwright + Newman | Ninguno abierto |
| **HU-02** | Cierre de sesión y rotación/revocación de Refresh Token | Must | Dado un usuario autenticado, al ejecutar `POST /logout` el refresh token queda revocado y cualquier intento en `POST /refresh` devuelve `401`. | CP-05, CP-06 | `SecW03RefreshTokenLogoutIntegrationTest`, `RefreshTokenServiceTest`, `E2E-05`, `sessionRegression.test.mjs` | Aprobado | Surefire + Playwright + Node | Ninguno abierto |
| **HU-03** | Registro, validación administrativa y gestión de perfil/contraseña | Must | Dado un repartidor nuevo, nace `EN_EVALUACION`; no puede auto-validarse ni registrarse como `ADMIN`; el usuario autenticado edita su perfil y contraseña con política segura. | CP-07, CP-08, CP-09, CP-10 | `RegistroRepartidorIntegrationTest`, `MiPerfilIntegrationTest`, `CambiarMiPasswordIntegrationTest`, `AuditoriaSeguridadB2B5B6B9IntegrationTest` | Aprobado | Surefire + Node (`perfil`, `password`) | Ninguno abierto |
| **HU-04** | Control de acceso por rol (RBAC) y propiedad de recursos (IDOR) | Must | Dado un usuario autenticado, toda petición a un endpoint de otro rol o recurso ajeno (URL directa o body manipulado) recibe `403` sin modificar datos. | CP-11, CP-12, CP-13 | `SecW06AutorizacionServidorIntegrationTest`, `ProductoSecurityIntegrationTest`, `DepositoSecurityIntegrationTest`, `PedidoOwnershipIntegrationTest`, `SecurityCriteriaMySqlIT`, `E2E-02` | Aprobado | Surefire + MySQL IT + Playwright | Ninguno abierto |
| **HU-05** | Gestión de comercios, depósitos, productos e inventario con alertas de stock | Must | Dado un comercio, gestiona sus productos/stock y recibe alertas al cruzar el stock mínimo; el descuento es atómico y concurrente. | CP-14, CP-15, CP-16 | `ComercioServiceTest`, `DepositoServiceTest`, `ProductoServiceTest`, `ItemInventarioServiceTest`, `PedidoStockIntegrationTest` | Aprobado | Surefire | Ninguno abierto |
| **HU-06** | Ciclo de vida completo de pedidos, cotización, ruteo y patrón State | Must | Dado un pedido creado, cotiza envío, descuenta stock, respeta transiciones State válidas y rechaza las inválidas con `409`; al cancelar restituye stock. | CP-17, CP-18, CP-19, CP-20 | `ServicioDePedidosImplTest`, `EstadoPedidoTransicionesTest`, `ServicioDeCotizacionTest`, `ServicioDeRutasTest`, `E2E-03` | Aprobado | Surefire + Playwright + Newman | Ninguno abierto |
| **HU-07** | Asignación asincrónica con ActiveMQ, reintentos, DLQ y resiliencia | Must | Cuando un pedido pasa a `LISTO_PARA_RETIRAR`, se publica tras el commit; duplicados son idempotentes; fallos repetidos van a `ActiveMQ.DLQ` y pueden reprocesarse; ante caída del broker el usuario no queda inconsistente. | CP-21, CP-22, CP-23 | `PedidoAsignacionAsincronaIntegrationTest`, `MensajeriaResilienciaIT`, `docker-smoke` (stop/start broker) | Aprobado | Surefire + Testcontainers | Límite documentado (ver §5) |
| **HU-08** | Integración SOAP con transportista externo y Circuit Breaker | Should | Dado un pedido `EXTERNO`, consulta/crea envío vía SOAP JAX-WS con timeout, reintento y circuit breaker ante fallas del legado. | CP-24, CP-25 | `TransportistaSoapAdapterTest`, `SoapEnvioClientTest`, `CircuitBreakerTest`, `TransportistaLegadoContratoTest` | Aprobado | Surefire + `transportista-legado` | Ninguno abierto |
| **HU-09** | Pagos de comercios y cobranzas de repartidores | Should | Dado un comercio con pedido pendiente de pago, valida tarjeta (Luhn) o CBU, registra pago o rechaza con `422` sin duplicar cobros. | CP-26, CP-27 | `PagoServiceTest`, `ValidadorMedioPagoTest`, `pagoValidacion.test.mjs` | Aprobado | Surefire + Node | Ninguno abierto |
| **HU-10** | Contratos API resilientes: Idempotency-Key, ETag/If-Match y Problem Details | Must | Un `POST /api/pedidos` repetido con misma `Idempotency-Key` crea 1 solo pedido; mismo key con distinto body devuelve `422`; `If-Match` viejo devuelve `412`; todos los errores cumplen RFC 9457. | CP-28, CP-29, CP-30 | `ApiResilienciaHttpIntegrationTest`, `ApiMySqlResilienciaIT`, `GlobalExceptionHandlerProblemDetailsTest` | Aprobado | Surefire + Testcontainers + Newman | Ninguno abierto |
| **HU-11** | Seguridad transversal (CORS, SQLi, XSS, logs sin PII, carga y responsive) | Must | Orígenes CORS no autorizados reciben `403`; entradas SQLi/XSS no alteran consultas ni devuelven HTML; logs enmascaran PII; API soporta 50 VUs con `p95 < 500 ms`; UI usable en `360/768/1280 px`. | CP-31, CP-32, CP-33, CP-34, CP-35 | `AuditoriaSeguridadB2B5B6B9IntegrationTest`, `E2E-04`, `E2E-06`, `perf/load.js` | Aprobado | Surefire + Playwright + k6 | Pendiente ZAP/Lighthouse (ver §5) |

---

## 3. Especificación de Casos de Prueba (≥ 40% Negativos y de Borde)

Se detallan **25 casos clave** representativos de la suite automatizada: **11 positivos (44%)** y **14 negativos / de borde (56%)**, superando ampliamente el mínimo del 40%.

| ID | Tipo | HU | Precondición | Datos de entrada | Pasos resumidos | Resultado esperado | Prioridad | Automatizado |
|---|---|---|---|---|---|---|---|---|
| **CP-01** | Positivo | HU-01 | Usuario `COMERCIO` `VALIDADO`. | `urbanshoes@da2back.com` / `admin123` | `POST /auth/login` | `200 OK`, JWT con `iss=logired-api`, `exp-iat <= 900s` y `refreshToken`. | Must | Sí |
| **CP-02** | **Negativo** | HU-01 | Usuario `VALIDADO` existente y usuario inexistente. | Clave errónea / email inexistente | `POST /auth/login` | `401 Unauthorized` con mismo mensaje genérico (sin enumeración de usuarios). | Must | Sí |
| **CP-03** | **Borde / Neg.** | HU-01 | Usuario `VALIDADO` con 0 intentos previos. | 5 claves inválidas consecutivas | 5x `POST /auth/login` | Intentos 1–4 → `401`; intento 5 → **`429 Too Many Requests`** + `Retry-After: 900` y cuenta `BLOQUEADO`. | Must | Sí |
| **CP-04** | **Negativo** | HU-01 | Token vencido, alterado, `alg=none`, otra clave o `iss` inválido/ausente. | Header `Authorization: Bearer <manipulado>` | `GET /usuarios/me` | `401 Unauthorized` en todas las variantes (`WWW-Authenticate: Bearer`). | Must | Sí |
| **CP-05** | Positivo | HU-02 | Sesión activa con `refreshToken` válido. | `{"refreshToken": "<vigente>"}` | `POST /auth/refresh` | `200 OK`, nuevo JWT y nuevo `refreshToken` distinto (rotación). | Must | Sí |
| **CP-06** | **Negativo** | HU-02 | Sesión cerrada con `POST /logout`. | `{"refreshToken": "<revocado>"}` | `POST /logout` → `POST /refresh` | Logout `200`; refresh posterior devuelve **`401 Unauthorized`**. | Must | Sí |
| **CP-07** | **Negativo** | HU-03 | Sin autenticación. | `POST /auth/register` con `rol: "ADMIN"` | Enviar payload | `400 Bad Request`; no se crea usuario en BD. | Must | Sí |
| **CP-08** | **Negativo** | HU-03 | Sin autenticación. | Registro `REPARTIDOR` inyectando `estado: "VALIDADO"`, `id: 999999` | `POST /auth/register` | `201 Created`, pero el servidor fuerza `estado=EN_EVALUACION` y asigna ID propio (anti Mass Assignment). | Must | Sí |
| **CP-09** | Positivo | HU-03 | Usuario autenticado. | Nuevo nombre/teléfono válidos | `PATCH /usuarios/me` | `200 OK`, persiste y sincroniza sesión sin exponer contraseña. | Should | Sí |
| **CP-10** | **Borde / Neg.** | HU-03 | Usuario autenticado cambiando clave. | Clave corta (<8), igual a actual o > límite de cambios | `PATCH /usuarios/me/password` | `400`/`422`/`429`; no cierra sesión ni limpia formulario ante error. | Must | Sí |
| **CP-11** | **Negativo** | HU-04 | `REPARTIDOR` autenticado. | Payload válido de `RegistroDepositoDTO` | `POST /depositos` | **`403 Forbidden`**; snapshot SHA-256 de todas las tablas MySQL idéntico. | Must | Sí |
| **CP-12** | **Negativo** | HU-04 | `COMERCIO` dueño de comercio A. | `comercioId` del comercio B | `POST /productos` y `GET /productos/comercio/{B}` | **`403 Forbidden`** (protección IDOR en servidor). | Must | Sí |
| **CP-13** | **Negativo** | HU-04 | `COMERCIO` o `REPARTIDOR` en navegador. | URL directa `/usuarios` o `/pedidos/nuevo` | `page.goto(...)` | `RoleGuard` redirige a `/dashboard` y nunca renderiza la vista restringida. | Must | Sí |
| **CP-14** | Positivo | HU-05 | `COMERCIO` con depósito e inventario. | Producto válido con stock 20 | `POST /api/pedidos` (cantidad 2) | `201 Created`, stock queda en 18. | Must | Sí |
| **CP-15** | **Borde / Neg.** | HU-05 | Stock disponible = 1 unidad. | 2 solicitudes concurrentes por 1 unidad | 2 threads paralelos `crearPedido` | Exactamente 1 éxito y 1 rechazo; stock final = 0 (nunca negativo). | Must | Sí |
| **CP-16** | Positivo | HU-06 | `COMERCIO` en navegador. | Producto del depósito + destino único | `/pedidos/nuevo` → Crear → Ver detalle → Cancelar | Pedido creado con cotización, listado, abierto en `/pedidos/:id` y cancelado con restitución de stock. | Must | Sí |
| **CP-17** | **Negativo** | HU-06 | Pedido ya `CANCELADO` o `ENTREGADO`. | `DELETE /api/pedidos/{id}/cancelar` repetido | Reintentar transición inválida | **`409 Conflict`**; stock e historial permanecen intactos. | Must | Sí |
| **CP-18** | Positivo | HU-07 | Pedido `LISTO_PARA_RETIRAR` + repartidor `DISPONIBLE`. | Evento `PedidoListoParaRetirarEvent` | ActiveMQ → `AsignadorAutomaticoPedidos` | Pedido pasa automáticamente a `ASIGNADO`. | Must | Sí |
| **CP-19** | **Borde / Neg.** | HU-07 | ActiveMQ real en contenedor. | Mensaje duplicado / payload inválido / sin repartidor | Publicar en cola `logired.pedidos.listos` | Duplicado descartado (idempotente); inválido o agotados reintentos cae a `ActiveMQ.DLQ` y se reprocesa al haber repartidor. | Must | Sí |
| **CP-20** | **Negativo** | HU-07 | Stack completo en ejecución. | Parada abrupta del contenedor `activemq` | `docker compose stop activemq` → `start` | Backend sigue vivo y operativo tras recuperación del broker. | Must | Sí |
| **CP-21** | Positivo | HU-08 | `transportista-legado` SOAP arriba. | Cotización y creación de envío `EXTERNO` | Llamada JAX-WS vía `TransportistaSoapAdapter` | Devuelve código de envío y seguimiento válidos según WSDL. | Should | Sí |
| **CP-22** | **Negativo** | HU-08 | Fallas simuladas consecutivas en SOAP. | 3 timeouts/faults seguidos | Invocar adapter 4 veces | `CircuitBreaker` abre el circuito y evita cascada de esperas. | Should | Sí |
| **CP-23** | **Borde** | HU-10 | MySQL real en Testcontainers. | 6 `POST /api/pedidos` simultáneos con misma `Idempotency-Key` | 6 hilos en paralelo | 1 único pedido persistido; respuestas reproducidas con `Idempotent-Replayed: true`; distinto body con misma clave → `422`. | Must | Sí |
| **CP-24** | **Negativo** | HU-10 | Pedido con `ETag` inicial `"v1"`. | 2 cancelaciones simultáneas con mismo `If-Match` | `DELETE .../cancelar` con `If-Match` | Una responde `200`, la otra **`412 Precondition Failed`** sin doble restitución. | Must | Sí |
| **CP-25** | **Negativo** | HU-11 | Endpoints públicos y protegidos. | Origin `https://atacante.example`, SQLi `' OR 1=1 --`, XSS `<script>` | `OPTIONS`, `POST /auth/login`, `GET/POST /productos` | CORS ajeno → `403` sin `ACA-Origin`; SQLi no filtra ni daña tablas; XSS devuelto como `application/json`; logs enmascaran emails (`v***@...`). | Must | Sí |

---

## 4. Informe de Ejecución (Resultados Reales Verificados)

Todas las cifras siguientes corresponden a ejecuciones reales realizadas sobre la rama `main` entre el 03/12/2026 y el 07/12/2026:

| Suite / Verificación | Comando ejecutado | Fecha | Resultado real | Umbral cátedra | Estado |
|---|---|---|---|---|---|
| **Backend unit + integración (Surefire)** | `DA2Back\mvnw.cmd -B verify` | 07/12/2026 | **811 tests**: 0 fallos, 0 errores, 0 omitidos (`1m 50s`) | 100% aprobada | **CUMPLE** |
| **Cobertura JaCoCo (`**/negocio/**`)** | Gate `jacoco:check` en `mvn verify` | 07/12/2026 | **94,62% líneas** (`2252/2380`) · **85,93% ramas** (`953/1109`) | ≥ 80% líneas / ≥ 70% ramas | **CUMPLE** |
| **Mutation Testing (PIT)** | `mvnw -Pmutation -Djacoco.skip=true test-compile pitest:mutationCoverage` | 03/12/2026 | **80% mutation score** (`1002/1254` muertos, test strength `89%`, `2m 54s`) | ≥ 60% | **CUMPLE** |
| **Resiliencia Testcontainers (MySQL 8.4 + ActiveMQ 6.1.7)** | `DA2Back\mvnw.cmd -B -Dtest=*ResilienciaIT test` | 07/12/2026 | **6 tests** (`ApiMySqlResilienciaIT`: 2, `MensajeriaResilienciaIT`: 4): 0 fallos (`1m 34s`) | Contenedores reales | **CUMPLE** |
| **Servicio legado SOAP (`transportista-legado`)** | `transportista-legado\..\DA2Back\mvnw.cmd -B test` | 07/12/2026 | **17 tests**: 0 fallos, 0 errores (`43s`) | Contrato SOAP/WSDL | **CUMPLE** |
| **Frontend lógica y sesión (Node.js)** | `DA2Front\npm test` | 07/12/2026 | **64 tests**: 64 aprobados, 0 fallos (`215 ms`) | Suite aprobada | **CUMPLE** |
| **E2E Navegador (Playwright Chromium)** | `e2e\npm test` (contra Docker Compose) | 07/12/2026 | **6 escenarios críticos**: 6 aprobados, 0 fallos (`24.7 s`) | ≥ 5 escenarios en CI | **CUMPLE** |
| **API Colección Postman / Newman** | `newman run postman/logired.postman_collection.json` | 03/12/2026 | **46 requests / 69 assertions**: 0 fallos (`5.8 s`) *(ampliada en repo con `newman-results.xml`)* | Colección versionada en CI | **CUMPLE** |
| **Prueba de carga (k6)** | `k6 run perf/load.js` (`50 VUs`, `5m`) | 03/12/2026 | `98.096` reqs, **`p(95) = 14.27 ms`**, **`error rate = 0.01%`**, `checks = 99.98%` | `p95 < 500 ms`, error `< 1%` | **CUMPLE** |
| **Escaneo de secretos (Gitleaks)** | `gitleaks detect --config .gitleaks.toml` (`fetch-depth: 0`) | 03/12/2026 | `124 commits` escaneados: **0 leaks** (1 falso positivo histórico dev en `.gitleaksignore`) | 0 secretos reales | **CUMPLE** |
| **SCA Dependencias (Trivy)** | `trivy fs --severity CRITICAL,HIGH --ignore-unfixed` | 07/12/2026 | **0 CVE CRITICAL/HIGH** en `DA2Back`, `DA2Front`, `transportista-legado` y `e2e` | 0 CRITICAL/HIGH sin mitigación | **CUMPLE** |
| **Docker Compose desde cero (G1)** | `docker compose up -d --build --wait` | 07/12/2026 | 5 contenedores `Healthy` (`mysql`, `activemq`, `transportista-legado`, `backend`, `frontend`) en < 5 min | ≤ 15 min, 1 comando | **CUMPLE** |

---

## 5. Registro de Defectos y Límites Conocidos (Regla de Honestidad — G9)

### 5.1 Defectos detectados durante el ciclo de QA y cerrados
| ID | Severidad | Módulo | Descripción | Resolución y verificación | Estado |
|---|---|---|---|---|---|
| **DEF-01** | Alta | Seguridad / Logs | `AdminSeeder` y `DevDataSeeder` imprimían credenciales/passwords en logs; `ControlIntentosLoginService` y servicios de mapas/email registraban emails y direcciones en texto plano. | Eliminadas claves de logs y enmascarado de emails (`v***@dominio.com`). Verificado en `SecurityCriteriaMySqlIT` y `AuditoriaSeguridadB2B5B6B9IntegrationTest`. | **Cerrado** |
| **DEF-02** | Crítica | Seguridad / CORS | `CorsConfig` permitía comodines amplios (`localhost:*`, `192.168.*:*`, `10.*.*.*:*`) con `allowCredentials=true`. | Restringido a lista explícita (`cors.allowed-origins`) con validación anti-`*` al arranque. Verificado con preflight `200`/`403` en test y Newman. | **Cerrado** |
| **DEF-03** | Alta | Seguridad / Auth | Al alcanzar 5 intentos fallidos de login se devolvía `401` en vez de `429 Too Many Requests` con `Retry-After`. | Creada `DemasiadosIntentosException` → HTTP `429` + `Retry-After: 900`. Verificado en `SecW01` y Newman. | **Cerrado** |
| **DEF-04** | Alta | Seguridad / JWT | `JwtService` no emitía ni exigía el claim `iss` (issuer). | Agregado `.issuer(issuer)` y `.requireIssuer(issuer)` (`logired-api`). Verificado en `JwtServiceTest` y `SecW02`. | **Cerrado** |
| **DEF-05** | Alta | Seguridad / Auth | `LogoutFilter` de Spring Security interceptaba `POST /logout` con `302`; faltaba revocación de refresh tokens. | Deshabilitado logout por formulario, implementada tabla `refresh_tokens` con hash SHA-256, rotación y revocación (`401`). | **Cerrado** |
| **DEF-06** | Crítica | Seguridad / IDOR | Endpoints de `Producto`, `Deposito`, `Inventario` e `ItemInventario` no validaban en todos los casos la propiedad del comercio/depósito autenticado. | Validación de ownership en servidor en cada endpoint (`403 Forbidden`). Verificado en `SecW06`. | **Cerrado** |
| **DEF-07** | Alta | Dependencias | Trivy reportaba 14 CVE (`10 HIGH`, `4 CRITICAL`) en dependencias de Jackson/Tomcat con Spring Boot `4.1.1`. | Actualizado a Spring Boot `4.1.3`. Reejecución de Trivy confirmó **0 CVE `CRITICAL/HIGH`**. | **Cerrado** |
| **DEF-08** | Media | Config / Git | `DA2Back/src/main/resources/application.properties` seguía trackeado en Git pese a estar en `.gitignore`. | Removido del índice en commit `cb7faf7`; plantillas mantenidas en `application-example.properties` y `.env.example`. | **Cerrado** |
| **DEF-09** | Media | Tests / Encoding | Archivos de tests `SecW01`, `SecW02` y `SecW03` tenían caracteres UTF-8 con doble codificación, provocando falsos fallos al comparar mensajes con tildes en Windows. | Normalizados a UTF-8 limpio y validados en `mvn verify` (811/811). | **Cerrado** |

### 5.2 Pendientes abiertos y límites conocidos (requieren acción externa o decisión de alcance)
| ID | Prioridad | Categoría | Descripción honesta del pendiente / límite | Acción recomendada antes de la entrega final |
|---|---|---|---|---|
| **PEND-01** | P0 | CI / G3 (A2) | El workflow CI requiere configurar el secret `SONAR_TOKEN` y las variables `SONAR_ORGANIZATION`, `SONAR_PROJECT_KEY` y `PIT_ENFORCE=true` en GitHub Settings para completar el Quality Gate remoto. | Configurar en GitHub Settings → Secrets and variables → Actions y ejecutar run sobre `main` y tag `v1.0-testing`. |
| **PEND-02** | P0 | Git / G2 & G5 | El tag `v1.0-testing` debe crearse sobre el commit final evaluado y los tickets en **Jira** deben reflejar los estados cerrados y vínculos a HU. | Crear tag `git tag -a v1.0-testing -m "..."` tras cerrar el último push y sincronizar Jira. |
| **PEND-03** | P0 | Secretos / G6 (A1) | En [`docs/auditoria-segunda-etapa-2026-11-05.md`](../auditoria-segunda-etapa-2026-11-05.md) se dejó asentado que la revocación de una credencial SMTP histórica dependía del dueño de la cuenta de correo. Gitleaks hoy pasa en verde (`0 leaks`) sobre los 124 commits con el falso positivo `dev` en `.gitleaksignore`. | Confirmar con el responsable la rotación definitiva de esa contraseña de aplicación SMTP. |
| **PEND-04** | P1 | Seguridad (B7/B8) | No se ejecutó todavía un escaneo **OWASP ZAP** (Baseline/Active autenticado) ni despliegue productivo con **TLS/HSTS** y evaluación de migración de `localStorage` a cookie `HttpOnly` + CSRF. | Ejecutar ZAP contra el stack Docker y adjuntar informe; documentar que TLS/HSTS se termina en reverse proxy de producción. |
| **PEND-05** | P1 | Mensajería (C4) | Como documenta [`DA2Back/RESILIENCIA.md`](../../DA2Back/RESILIENCIA.md#L66-L69), la publicación post-commit a ActiveMQ es *best effort*: si el broker está caído al momento exacto del commit, el pedido queda consistente (`LISTO_PARA_RETIRAR`, asignable manualmente) pero no se encola automáticamente. | Evolución futura: implementar patrón Outbox o barrido periódico de pedidos `LISTO_PARA_RETIRAR` sin repartidor. |
| **PEND-06** | P2 | Accesibilidad (F7) | Se validó responsive (`360/768/1280 px`) sin desborde en Playwright (`E2E-06`), pero resta adjuntar la captura de puntuación **Lighthouse / axe** (objetivo ≥ 90 WCAG 2.2 AA). | Correr Lighthouse en Chrome DevTools sobre `http://localhost:3000` y adjuntar captura. |

---

## 6. Informe de Seguridad

### 6.1 Controles implementados y verificados
- **Autenticación y sesiones (`OWASP A07 / ASVS V2-V3`):**
  - Contraseñas hasheadas con **BCrypt** con sal única por usuario (`SEC-W04`).
  - Bloqueo automático al 5.º intento fallido de login con respuesta **HTTP `429 Too Many Requests`** y cabecera `Retry-After: 900`, sin revelar si el usuario existe (`SEC-W01` / `B3`).
  - Access tokens JWT firmados con HS256/384, vigencia máxima forzada de **15 minutos** (`MAX_EXPIRATION_MS`), emisión y validación obligatoria del claim **`iss`** (`logired-api`), rechazo `401` ante tokens vencidos, alterados, otra clave o `alg: "none"` (`SEC-W02` / `B4`).
  - Refresh tokens opacos de 256 bits persistidos exclusivamente como **hash SHA-256**, con rotación en cada uso, detección de reúso (revoca todas las sesiones del usuario) y revocación efectiva en `POST /logout` (`SEC-W03`).
- **Control de acceso (`OWASP A01 / ASVS V4`):**
  - Autorización por rol declarada en `SecurityConfig` (política *deny-by-default* al final con `.anyRequest().hasRole(ADMIN)`) y reforzada en cada endpoint/servicio con validación de **ownership** (`SEC-W05` / `SEC-W06`), además de `RoleGuard` en frontend.
- **Protección de entradas, CORS y errores (`OWASP A03 / A05`):**
  - CORS restringido a orígenes explícitos (`CorsConfig`), prohibiendo comodines `*` con `allowCredentials=true` (`B2`).
  - DTOs específicos y asignación explícita evitando **Mass Assignment** sobre `id`, `rol`, `estado`, `costoEnvio`, `comercioId` y `repartidorId` (`B5`).
  - Consultas JPA parametrizadas (sin SQL concatenado), respuestas REST siempre en `application/json` o `application/problem+json` (RFC 9457) sin stack traces al cliente, y escape HTML en plantillas de correo (`EmailNotificationSender`) (`B6` / `D6`).
  - Cabeceras de seguridad en Nginx (`Content-Security-Policy`, `X-Content-Type-Options: nosniff`) verificadas en `docker-smoke`.
  - Enmascaramiento de emails (`v***@dominio.com`) y eliminación de credenciales/direcciones en logs (`B9`).
- **Cadena de suministro y secretos (`OWASP A06`):**
  - **Trivy SCA:** `0 CVE CRITICAL/HIGH` en los 4 manifests del monorepo (`B1`).
  - **Gitleaks:** `0` secretos reales en el historial completo (`A1` / `G6`).

---

## 7. Declaración y Plan de Uso de Inteligencia Artificial (G8 / A5)

### 7.1 Herramientas, modelos y alcance de uso
| Herramienta | Modelos / versiones utilizados | Propósito principal |
|---|---|---|
| **Antigravity (Agente de codificación IDE)** | Modelos de la familia Gemini y Claude (asistente integrado en el entorno de desarrollo durante el 2.º cuatrimestre 2026) | Auditoría de brechas de seguridad, diseño e implementación guiada de controles (`SEC-W03`, `SEC-W06`, `B2–B9`), generación de suites de pruebas (JUnit/MockMvc, Newman, k6, Playwright) y consolidación de documentación QA. |
| **Herramientas de verificación deterministas (no IA)** | Maven Surefire, JaCoCo `0.8.13`, PIT `1.19.1`, Testcontainers `2.0.5`, Playwright `1.52`, Newman `6`, k6, Gitleaks `8.21.2`, Trivy `0.76.2` | Ejecución objetiva y verificación real de todo cambio producido. |

### 7.2 Prompts representativos empleados
1. *Seguridad (SEC-W03 / SEC-W06):* "Solucionar SEC-W03 (revocación de refresh token tras `POST /logout` devolviendo `401` al intentar renovar) y SEC-W06 (validación de autorización y propiedad en servidor en cada request) con tests de integración."
2. *Endurecimiento basado en auditoría (Grupo B):* "Implementar B2 (CORS con orígenes explícitos), B3 (HTTP `429` + `Retry-After`), B4 (claim `iss` en JWT), B9 (enmascaramiento de PII en logs) y B5/B6 (tests de Mass Assignment y SQLi/XSS), ejecutar `mvn test` y corregir tests existentes que se rompan."
3. *Gates de CI y E2E (Grupos D, E y F):* "Ejecutar PIT mutation testing, crear colección Postman/Newman y script k6 de 50 VUs por 5 min, verificar Gitleaks y Trivy, e implementar 6 escenarios críticos E2E con Playwright integrados en CI."

### 7.3 Decisiones de aceptación, rechazo y corrección humana
- **Aceptado con validación:** Estructura de `RefreshTokenService` (hash SHA-256 + rotación + detección de reúso), validaciones de ownership en controladores, suite `AuditoriaSeguridadB2B5B6B9IntegrationTest`, colección Newman, script k6 y suite Playwright E2E.
- **Rechazado o corregido durante la revisión:**
  - En una primera propuesta de `POST /logout` la respuesta era `204 No Content` (cuerpo vacío); el equipo decidió devolver `200 OK` con mensaje JSON explícito para facilitar la validación y demostración en Postman.
  - Se rechazó ocultar CVEs en `.trivyignore` o deshabilitar jobs fallidos para forzar un CI verde; en su lugar se actualizó a Spring Boot `4.1.3` y se resolvió la caché Maven de ambos módulos en CI.
  - En la primera corrida de Playwright E2E, la IA asumió que `REPARTIDOR` redirigía directamente a `/mis-pedidos` tras login y usó un selector genérico de heading `Pedidos`; al ejecutar contra el stack real se contrastó con `routePermissions.js` y el DOM real, corrigiendo las aserciones sin relajar el control de seguridad.
  - Al detectar un hallazgo histórico de Gitleaks en `application-dev.properties` (commit `8d75e29`), se verificó manualmente con `git show` que era un valor público de ejemplo de desarrollo y se documentó en `.gitleaksignore` en lugar de reescribir el historial Git unilateralmente.

### 7.4 Validación humana obligatoria
Ningún código generado o asistido por IA se integró a `main` sin:
1. Revisión del diff línea por línea por un integrante del equipo.
2. Ejecución real en terminal de las pruebas automatizadas (Maven, Node, Testcontainers, Newman, k6, Playwright, Gitleaks y Trivy) y pruebas manuales en Postman/navegador.
3. Contraste de que los informes y métricas reflejen únicamente salidas verificadas (regla de honestidad G9).

### 7.5 Plan futuro de uso de IA
Para futuras iteraciones de LogiRed se adopta como política del equipo: (a) nunca compartir secretos, tokens reales ni datos personales de clientes en prompts; (b) utilizar IA como apoyo para diseño de casos borde, refactoring y revisión estática asistida; (c) mantener gates deterministas obligatorios en CI (cobertura, mutación, SCA, secretos, E2E y carga) como único criterio de aceptación de Pull Requests.

---

## 8. Lecciones Aprendidas

1. **Seguridad y configuraciones por defecto de frameworks:** Deshabilitar el `LogoutFilter` por defecto de Spring Security fue indispensable para que `POST /logout` funcionara como API REST y no devolviera redirecciones `302`. Asimismo, los comodines CORS (`localhost:*`) con credenciales abiertas son un riesgo frecuente en desarrollo que debe restringirse desde el inicio mediante variables de entorno.
2. **El valor de las pruebas contra infraestructura real:** Las pruebas unitarias y H2 en memoria no detectan deadlocks de InnoDB, problemas de codificación, caídas de ActiveMQ ni selectores reales del DOM. Incorporar **Testcontainers** (`MySQL 8.4` + `ActiveMQ 6.1.7`), **Newman**, **k6** y **Playwright** sobre `docker compose` reveló y permitió corregir fallos reales antes de la entrega.
3. **Calidad de tests más allá de la cobertura de líneas:** La cobertura JaCoCo superaba el 94%, pero **PIT Mutation Testing** (80% global) señaló con precisión módulos con menor cobertura unitaria (como `transportista.negocio`, cubierto mayormente por tests de integración), guiando dónde reforzar pruebas con mayor retorno.
4. **Higiene de secretos y archivos de entorno:** Agregar un archivo a `.gitignore` después de haberlo commiteado no lo remueve del repositorio ni del historial. Ejecutar **Gitleaks** con `fetch-depth: 0` desde las primeras etapas evita exposiciones históricas costosas de remediar.
5. **Reproducibilidad y disciplina de CI:** Mantener un único comando (`docker compose up --build`) junto a scripts de prueba desacoplados (`postman/`, `perf/`, `e2e/`) redujo el tiempo de validación integral de punta a punta a menos de 10 minutos, garantizando evidencia repetible para la defensa del TP.
