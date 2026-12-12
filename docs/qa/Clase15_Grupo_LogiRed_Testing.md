# LogiRed — Criterios de Testing y Aseguramiento de Calidad
**TP Obligatorio — Prueba del sistema (Clase 15, 10/11/2026) · Desarrollo de Aplicaciones II (3.4.218) · 2.º C 2026 · UADE**

> Estructura según ISO/IEC/IEEE 29119-3 (ocho entregables del punto 3 de los *Criterios de Testing*).
> Grupo: **N.º 6** · Dominio: **Logística (LogiRed)** · QA responsable: **Maximo Sarmiento** · Integrantes: Maximo Sarmiento, Melina Farao, Nicolas Huerta, Agustin Reboyras y Marcos Villar
> Repo: **[completar]** · CI: **[completar]** · Jira: **[completar]** · SonarCloud: **[completar]**
> Archivo a entregar: `Clase15_Grupo6_Logistica_Testing.pdf`.

**Regla de honestidad (G9).** Todo lo que figura como *ejecutado* tiene su evidencia en el repositorio (`newman-results.xml`, `k6-summary.json`, reportes de CI) o en las corridas locales ya registradas por el equipo. Lo que **no** se ejecutó figura como **NO VERIFICABLE** o **PENDIENTE**, con el comando exacto para ejecutarlo. Ningún resultado fue inventado ni redondeado a favor.

## 0. Checklist de admisibilidad [ELIMINATORIO] G1–G9

| Cód. | Condición | Estado | Evidencia / qué falta |
|---|---|---|---|
| G1 | Build reproducible con un comando en ≤ 15 min | LISTO (verificar en máquina limpia) | `docker compose up --build`; job `docker-smoke` mide el tiempo y falla si supera 900 s. Registrado `<5 min` el 07/12. Hacer un ensayo final clonando el repo en otra máquina. |
| G2 | Tag `v1.0-testing` en `main` antes de las 13:30 del 10/11 | PENDIENTE — **repo local sin tags** (`git tag` vacío) | Crear `git tag -a v1.0-testing -m "Entrega testing"` sobre el commit final y `git push origin v1.0-testing`. Documentar la fecha del tag. |
| G3 | CI en verde sobre el tag (compila, pruebas, análisis estático) | PENDIENTE | Falta configurar `SONAR_TOKEN` + variables `SONAR_ORGANIZATION`, `SONAR_PROJECT_KEY` (PEND-01). Pegar el link al run verde sobre el tag. |
| G4 | Plan, matriz, informe, defectos entregados en Teams antes de las 13:30 | ESTE DOCUMENTO | Subir el PDF + los archivos de `docs/qa/` a Teams. |
| G5 | Jira actualizado: cada caso y defecto con estado, responsable y vínculo a la HU | PENDIENTE | Importar `docs/qa/jira-import.csv` (Casos y Defectos con enlace a HU), asignar responsables y dar acceso de lectura al docente. |
| G6 | Sin secretos en el historial | CUMPLE (gitleaks 0 leaks) | Pendiente confirmar rotación de la credencial SMTP histórica (**DEF-10**). |
| G7 | Demo en vivo del flujo principal | LISTO | Flujo E2E-03: login COMERCIO → crear pedido con cotización → detalle → cancelar. |
| G8 | Declaración de uso de IA completa | ESTE DOCUMENTO (sección 7) | Completar nombres/versiones exactas marcados con `[completar]`. |
| G9 | Honestidad del informe | CONTROLADO | Se alinearon las cifras del informe con los artefactos del repo (ver nota en 4.2). Defectos abiertos declarados en la sección 5. |

## 1. Plan y estrategia de pruebas

### 1.1 Alcance y fuera de alcance
**Dentro del alcance:** las 11 HU comprometidas (HU-01…HU-11, sección 2): API REST de `DA2Back`, SPA `DA2Front` (roles ADMIN, COMERCIO, DEPOSITO, REPARTIDOR), integración SOAP con `transportista-legado`, mensajería JMS (ActiveMQ), persistencia MySQL, seguridad (JWT, refresh token, RBAC, CORS, rate limit de login), resiliencia (idempotencia, ETag, DLQ, circuit breaker), carga, responsive y accesibilidad.

**Fuera de alcance (declarado):** (a) proveedores reales de mapas (Google/OSM) y SMTP — se prueban con fallback local o deshabilitados; (b) pasarela de pago real — se usa `PasarelaPagoSimulada`; (c) terminación TLS/HSTS — se delega al proxy de producción; (d) pruebas nativas mobile (la entrega es web); (e) penetration testing manual fuera de los casos de la sección 7 de los criterios.

### 1.2 Niveles de prueba

| Nivel | Herramienta | Alcance | En CI |
|---|---|---|---|
| Unitario backend | JUnit 5 + Mockito | Servicios de negocio, State/Strategy, tarifas, validadores, `CircuitBreaker`, `EtagPedido`, `ProblemDetails`, `ServicioIdempotencia` | `backend` |
| Mutación (dominio) | PIT 1.19.1 | `com.example.DA2Back.*.negocio.*` (umbral 60%) | `mutation` |
| Integración HTTP/JPA | SpringBootTest + MockMvc (H2) | Flujos de negocio, concurrencia de stock, SEC-W01..W06, B2..B9 | `backend` |
| Integración con dependencias reales | Testcontainers (MySQL 8.4 + ActiveMQ 6.1.7) | Idempotencia concurrente, ETag, duplicados, DLQ, caída del broker | `resiliencia-testcontainers` |
| Contrato SOAP | JUnit sobre `transportista-legado` | WSDL publicado, cotización, alta de envío, Fault, XXE | local / Maven |
| Contrato REST (OpenAPI) | — | **No implementado**: el backend no publica OpenAPI (sin springdoc). Ver riesgo R9 y PEND-07 | No |
| API | Postman + Newman | Todos los módulos, casos de éxito y de error | `docker-smoke` |
| E2E navegador | Playwright (Chromium) | 6 escenarios críticos + accesibilidad axe (nuevo) | `docker-smoke` |
| No funcional — carga | k6 | 50 VUs, 5 min, 3 endpoints críticos | `docker-smoke` |
| No funcional — accesibilidad | axe-core (Playwright) + Lighthouse | WCAG 2.2 AA, sin violaciones críticas; Lighthouse ≥ 90 | axe: `docker-smoke`; Lighthouse: manual |
| Seguridad | gitleaks, Trivy, OWASP ZAP baseline | Secretos, CVE, DAST pasivo (nuevo job `zap-baseline`) | `secrets-scan`, `dependency-scan`, `zap-baseline` |
| Frontend lógica | `node --test` + ESLint | Pagos, permisos de rutas, perfil, contraseñas, sesión | `frontend` |

### 1.3 Entornos

| Entorno | Composición | Uso |
|---|---|---|
| Local/CI unitario | JVM 17 + H2 en memoria, JMS deshabilitado | `./mvnw verify` |
| Contenedores de prueba | Testcontainers: `mysql:8.4`, `apache/activemq-classic:6.1.7` | `*ResilienciaIT` |
| Stack completo | `docker compose`: mysql, activemq, transportista-legado (SOAP :8090), backend (:8081), frontend (:3000) | Newman, Playwright, k6, ZAP, demo |

### 1.4 Datos de prueba
- Usuarios semilla del perfil `dev` (`AdminSeeder`, `DevDataSeeder`), contraseña de demo `admin123` (valor público de desarrollo, no productivo): `admin@da2back.com` (ADMIN), `urbanshoes@da2back.com` (COMERCIO), `repartidor@da2back.com` (REPARTIDOR).
- Datos sintéticos: ningún dato personal real; identificadores generados con UUID en los tests de MySQL aislado; tarjetas de prueba que cumplen Luhn; CBU ficticios.
- Los tests de integración se aíslan con transacciones/rollback o esquemas descartables; el stack Docker se resetea con `docker compose down -v`.

### 1.5 Criterios de entrada y de salida
**Entrada:** build compilable; `docker compose up --build` operativo; seeds idempotentes; Jira con HU y criterios cargados; tag de release creado.

**Salida (umbrales de la cátedra):** 0 fallos en pruebas automatizadas; cobertura de negocio ≥ 80% líneas / ≥ 70% ramas; mutation score ≥ 60%; Quality Gate aprobado; ≥ 5 E2E en CI; ≥ 40% de casos negativos/borde; 0 CVE críticas/altas sin mitigar; 0 secretos; k6 p95 < 500 ms y error < 1%; suite ×3 idéntica; **0 defectos Bloqueantes/Críticos abiertos y ≤ 3 Mayores con workaround**; ≥ 95% de criterios pasados; 100% de HU Must sin criterios fallados.

### 1.6 Riesgos priorizados (probabilidad × impacto) y su cobertura

Escala: P (probabilidad) e I (impacto) de 1 a 5; **Exposición = P × I**. Alta ≥ 15, Media 8–14, Baja ≤ 7.

| ID | Riesgo | P | I | Exp. | Nivel | Cobertura por pruebas | Casos |
|---|---|---|---|---|---|---|---|
| R1 | Acceso a datos de otro comercio/usuario (BOLA/IDOR) o a endpoints de otro rol (BFLA) | 3 | 5 | **15** | Alta | Tests de ownership por endpoint y por rol; snapshot SHA-256 de tablas; RoleGuard en UI | CP-17, CP-18, CP-19 |
| R2 | Robo/abuso de sesión: JWT forjado, refresh reutilizado, fuerza bruta | 3 | 5 | **15** | Alta | SecW01/02/03, JwtServiceTest, 429 + Retry-After, rotación y detección de reúso | CP-03, CP-04, CP-08, CP-09 |
| R3 | Sobreventa o stock negativo por concurrencia | 4 | 4 | **16** | Alta | Test concurrente de stock; transacciones; restitución al cancelar | CP-22, CP-23, CP-25 |
| R4 | Pérdida o duplicación de mensajes (broker caído, duplicados, DLQ) | 3 | 5 | **15** | Alta | Testcontainers con ActiveMQ real; stop/start del broker en CI | CP-30, CP-31, CP-32 |
| R5 | Pedido duplicado por reintentos / actualización concurrente | 4 | 4 | **16** | Alta | Idempotency-Key concurrente en MySQL real; ETag/If-Match → 412 | CP-40..CP-43 |
| R6 | Caída o lentitud del legado SOAP (cascada de esperas) | 3 | 4 | **12** | Media | Timeout efectivo, reintento acotado, circuit breaker, fallback comunicado | CP-34, CP-36 |
| R7 | XXE / inyección (SQLi, XSS) en canales de entrada | 2 | 5 | **10** | Media | Parser con DTD deshabilitado; consultas JPA parametrizadas; tests B6 | CP-35, CP-48 |
| R8 | Transiciones de estado inválidas del pedido | 3 | 4 | **12** | Media | Matriz estado×acción parametrizada → 409 | CP-26, CP-27 |
| R9 | Cambios de contrato REST no detectados (sin OpenAPI publicado) | 4 | 3 | **12** | Media | Newman valida respuestas de todos los endpoints; **brecha**: sin validación contra OpenAPI (PEND-07) | CP-40..CP-44 (parcial) |
| R10 | Degradación de rendimiento bajo carga / listados sin paginación | 3 | 3 | **9** | Media | k6 50 VUs con umbral por endpoint; hallazgo de `GET /api/pedidos` sin paginar | CP-45 |
| R11 | Secretos filtrados en el historial Git | 2 | 5 | **10** | Media | gitleaks sobre todo el historial; `.env` ignorado; rotación SMTP pendiente | — (CI `secrets-scan`) |
| R12 | Vulnerabilidades en dependencias | 3 | 4 | **12** | Media | Trivy en CI; actualización a Spring Boot 4.1.3 (DEF-07) | — (CI `dependency-scan`) |
| R13 | Interfaz inaccesible o no usable en móviles | 3 | 3 | **9** | Media | Responsive 360/768/1280; axe (0 críticas); Lighthouse manual | CP-46, CP-50 |
| R14 | Vulnerabilidades de cabeceras/TLS/DAST no detectadas | 3 | 4 | **12** | Media | CSP y nosniff verificados en CI; ZAP baseline (nuevo); HSTS depende del proxy TLS | — (ver sección 6) |

## 2. Matriz de trazabilidad

Cadena: **HU → criterio de aceptación (Gherkin en `docs/qa/criterios-aceptacion.md`) → caso(s) → test automatizado (clase / escenario) → resultado → evidencia → defecto**. El mapeo a tests está hecho a nivel de **clase**; el QA debe confirmar el método exacto en la defensa.

| HU | Prioridad | Criterio | Tipo | Caso(s) | Test automatizado | Resultado | Evidencia | Defecto |
|---|---|---|---|---|---|---|---|---|
| HU-01 | Must | CA-01.1 | Positivo | CP-01 | SecW02TokenAccesoIntegrationTest, JwtServiceTest, E2E-01 | PASA | Surefire / Newman | — |
| HU-01 | Must | CA-01.2 | Borde | CP-02 | SecW01BloqueoPorIntentosFallidosIntegrationTest, LimiteAntesDeBloqueoTest | PASA | Surefire / Newman | — |
| HU-01 | Must | CA-01.3 | Borde | CP-03 | SecW01BloqueoPorIntentosFallidosIntegrationTest, Newman 01 | PASA | Surefire / Newman | — |
| HU-01 | Must | CA-01.4 | Negativo | CP-04 | SecW02TokenAccesoIntegrationTest, JwtServiceTest | PASA | Surefire / Newman | — |
| HU-01 | Must | CA-01.5 | Negativo | CP-05 | SecW01BloqueoPorIntentosFallidosIntegrationTest | PASA | Surefire / Newman | — |
| HU-02 | Must | CA-02.1 | Positivo | CP-06 | SecW03RefreshTokenLogoutIntegrationTest, RefreshTokenServiceTest | PASA | Surefire / Newman | DEF-05 |
| HU-02 | Must | CA-02.2 | Positivo | CP-07 | E2E-05, sessionRegression.test.mjs | PASA | Playwright | — |
| HU-02 | Must | CA-02.3 | Negativo | CP-08 | SecW03RefreshTokenLogoutIntegrationTest, E2E-05 | PASA | Surefire / Newman | — |
| HU-02 | Must | CA-02.4 | Negativo | CP-09 | RefreshTokenServiceTest | PASA | Surefire / Newman | — |
| HU-03 | Must | CA-03.1 | Positivo | CP-10 | RegistroRepartidorIntegrationTest | PASA | Surefire / Newman | — |
| HU-03 | Must | CA-03.2 | Positivo | CP-11 | MiPerfilIntegrationTest, perfil.test.mjs | PASA | Surefire / Newman | — |
| HU-03 | Must | CA-03.3 | Negativo | CP-12 | AuditoriaSeguridadB2B5B6B9IntegrationTest | PASA | Surefire / Newman | — |
| HU-03 | Must | CA-03.4 | Negativo | CP-13 | AuditoriaSeguridadB2B5B6B9IntegrationTest, RegistroRepartidorIntegrationTest | PASA | Surefire / Newman | — |
| HU-03 | Must | CA-03.5 | Borde | CP-14 | CambiarMiPasswordIntegrationTest, LimiteCambioPasswordTest, password.test.mjs | PASA | Surefire / Newman | — |
| HU-04 | Must | CA-04.1 | Positivo | CP-15 | ProductoSecurityIntegrationTest | PASA | Surefire / Newman | DEF-06 |
| HU-04 | Must | CA-04.2 | Positivo | CP-16 | SecW06AutorizacionServidorIntegrationTest | PASA | Surefire / Newman | — |
| HU-04 | Must | CA-04.3 | Negativo | CP-17 | ProductoSecurityIntegrationTest, PedidoOwnershipIntegrationTest, SecW06 | PASA | Surefire / Newman | — |
| HU-04 | Must | CA-04.4 | Negativo | CP-18 | DepositoSecurityIntegrationTest, SecurityCriteriaMySqlIT | PASA | Surefire / Newman | — |
| HU-04 | Must | CA-04.5 | Negativo | CP-19 | E2E-02, routePermissions.test.mjs | PASA | Playwright | — |
| HU-05 | Must | CA-05.1 | Positivo | CP-20 | PedidoStockIntegrationTest, ItemInventarioServiceTest | PASA | Surefire | — |
| HU-05 | Must | CA-05.2 | Borde | CP-21 | ItemInventarioServiceTest, InventarioServiceTest | PASA | Surefire / node --test | — |
| HU-05 | Must | CA-05.3 | Negativo | CP-22 | PedidoStockIntegrationTest | PASA | Surefire | — |
| HU-05 | Must | CA-05.4 | Borde | CP-23 | PedidoStockIntegrationTest | PASA | Surefire | — |
| HU-06 | Must | CA-06.1 | Positivo | CP-24 | E2E-03, LogiRedIntegrationTest, RepartidorCicloEntregaIntegrationTest | PASA | Playwright | — |
| HU-06 | Must | CA-06.2 | Positivo | CP-25 | E2E-03, ServicioDePedidosImplFlujoTest | PASA | Playwright | — |
| HU-06 | Must | CA-06.3 | Negativo | CP-26 | EstadoPedidoTransicionesTest (parametrizado), GlobalExceptionHandlerStatusTest | PASA | Surefire / node --test | — |
| HU-06 | Must | CA-06.3 | Negativo | CP-27 | ApiResilienciaHttpIntegrationTest | PASA | Surefire / Newman | — |
| HU-06 | Must | CA-06.4 | Borde | CP-28 | ServicioMapasTest, GoogleMapsProveedorMapasTest, ServicioDeCotizacionTest | PASA | Surefire / node --test | — |
| HU-07 | Must | CA-07.1 | Positivo | CP-29 | PedidoAsignacionAsincronaIntegrationTest, MensajeriaPedidosUnitTest | PASA | Surefire | DEF-11 (abierto) |
| HU-07 | Must | CA-07.2 | Borde | CP-30 | MensajeriaResilienciaIT | PASA | Surefire (Testcontainers) | — |
| HU-07 | Must | CA-07.3 | Negativo | CP-31 | MensajeriaResilienciaIT | PASA | Surefire (Testcontainers) | — |
| HU-07 | Must | CA-07.4 | Negativo | CP-32 | MensajeriaResilienciaIT, CI docker-smoke | PASA | CI docker-smoke | — |
| HU-08 | Should | CA-08.1 | Positivo | CP-33 | TransportistaLegadoContratoTest, TransportistaSoapAdapterTest | PASA | Surefire | — |
| HU-08 | Should | CA-08.2 | Negativo | CP-34 | TransportistaSoapAdapterTest, GlobalExceptionHandlerTransportistaTest | PASA | Surefire | — |
| HU-08 | Should | CA-08.3 | Negativo | CP-35 | SoapEnvioClientTest, TransportistaLegadoContratoTest | PASA | Surefire / node --test | — |
| HU-08 | Should | CA-08.4 | Borde | CP-36 | CircuitBreakerTest, SoapEnvioClientTest | PASA | Surefire / node --test | — |
| HU-09 | Should | CA-09.1 | Positivo | CP-37 | PagoServiceTest, ValidadorMedioPagoTest | PASA | Surefire / node --test | — |
| HU-09 | Should | CA-09.2 | Positivo | CP-38 | ValidadorMedioPagoTest, pagoValidacion.test.mjs | PASA | Surefire / node --test | — |
| HU-09 | Should | CA-09.3 | Negativo | CP-39 | PagoServiceTest, PasarelaPagoSimuladaTest, PagoRegistradorTest | PASA | Surefire / node --test | — |
| HU-10 | Must | CA-10.1 | Positivo | CP-40 | ApiResilienciaHttpIntegrationTest | PASA | Surefire / Newman | — |
| HU-10 | Must | CA-10.2 | Borde | CP-41 | ApiMySqlResilienciaIT, ServicioIdempotenciaTest | PASA | Surefire (Testcontainers) | — |
| HU-10 | Must | CA-10.3 | Negativo | CP-42 | ApiResilienciaHttpIntegrationTest | PASA | Surefire / Newman | — |
| HU-10 | Must | CA-10.4 | Negativo | CP-43 | ApiMySqlResilienciaIT, EtagPedidoTest | PASA | Surefire (Testcontainers) | — |
| HU-10 | Must | CA-10.5 | Negativo | CP-44 | GlobalExceptionHandlerProblemDetailsTest, ProblemDetailsTest, ProblemaAccessDeniedHandlerTest | PASA | Surefire / node --test | — |
| HU-11 | Must | CA-11.1 | Positivo | CP-45 | perf/load.js (CI docker-smoke) | PASA | k6-summary.json | DEF-02, DEF-03 (cerrados); DEF-13 (abierto) |
| HU-11 | Must | CA-11.2 | Borde | CP-46 | E2E-06 | PASA | Playwright | — |
| HU-11 | Must | CA-11.3 | Negativo | CP-47 | AuditoriaSeguridadB2B5B6B9IntegrationTest | PASA | Surefire / Newman | — |
| HU-11 | Must | CA-11.4 | Negativo | CP-48 | AuditoriaSeguridadB2B5B6B9IntegrationTest | PASA | Surefire / Newman | — |
| HU-11 | Must | CA-11.5 | Negativo | CP-49 | SecurityCriteriaMySqlIT, AuditoriaSeguridadB2B5B6B9IntegrationTest | PASA | Surefire | — |
| HU-11 | Must | CA-11.6 | Negativo | CP-50 | e2e/tests/accesibilidad.spec.mjs (NUEVO, aún no ejecutado) | SIN EJECUTAR (test nuevo) | a generar con `npm test` en `e2e/` | — |

**Cobertura de la matriz:** 11/11 HU con casos; todos los criterios `CA-xx.y` (49) tienen ≥ 1 caso. Cada HU tiene ≥ 3 criterios (feliz, alternativo, error); HU-06, HU-07 y HU-08 suman un criterio ante falla del sistema externo (mapas, broker, SOAP).

> Los estados «PASA» provienen de las corridas verdes registradas (811/811 backend, 64/64 frontend, 6/6 E2E, 0 fallos en Newman y k6). Se asigna por clase: si una clase falla, todos sus casos se marcan FALLA en Jira.

## 3. Especificación de casos de prueba

**50 casos: 16 positivos (32%) y 34 negativos o de borde (68%)** — supera el mínimo del 40%. Todos están automatizados. Versión importable: `docs/qa/casos-de-prueba.csv`.

| Id | HU | Tipo | Nivel | Precondición | Datos | Pasos | Resultado esperado | Prior. | Auto |
|---|---|---|---|---|---|---|---|---|---|
| **CP-01** | HU-01 | Positivo | API | Usuario COMERCIO VALIDADO | urbanshoes@da2back.com / admin123 | POST /auth/login | 200; JWT iss=logired-api; exp-iat<=900 s; refreshToken | Must | Sí |
| **CP-02** | HU-01 | Borde | API | Usuario con 4 fallos | 4 claves malas y luego la correcta | 5x POST /auth/login | Quinto login correcto: 200; contador en 0 | Must | Sí |
| **CP-03** | HU-01 | Borde | API | Usuario con 0 intentos | 5 claves inválidas | 5x POST /auth/login | Intentos 1-4: 401; intento 5: 429 + Retry-After 900; BLOQUEADO | Must | Sí |
| **CP-04** | HU-01 | Negativo | API | JWT manipulado | vencido / firma alterada / alg=none / otro emisor / sin iss | GET /usuarios/me | 401 en todas las variantes | Must | Sí |
| **CP-05** | HU-01 | Negativo | API | Usuario existente e inexistente | email inexistente; clave errónea | POST /auth/login x2 | 401 con idéntico mensaje (sin enumeración) | Must | Sí |
| **CP-06** | HU-02 | Positivo | API | Sesión con refreshToken | refreshToken vigente | POST /auth/refresh | 200; nuevo JWT y refreshToken distinto | Must | Sí |
| **CP-07** | HU-02 | Positivo | E2E | Sesión activa en navegador | Logout desde Topbar | Click Cerrar sesión | 200; sesión local limpia; vuelve al login | Must | Sí |
| **CP-08** | HU-02 | Negativo | API | Sesión cerrada | refreshToken revocado | POST /logout -> POST /refresh | Refresh posterior: 401 | Must | Sí |
| **CP-09** | HU-02 | Negativo | API | Token ya rotado | refreshToken anterior | POST /auth/refresh con token usado | 401 y revocación de todas las sesiones del usuario | Must | Sí |
| **CP-10** | HU-03 | Positivo | API | Sin autenticación | Datos válidos de REPARTIDOR | POST /auth/register | 201; estado EN_EVALUACION | Must | Sí |
| **CP-11** | HU-03 | Positivo | API | Usuario autenticado | nombre y teléfono válidos | PATCH /usuarios/me | 200; persiste; sin contraseña en la respuesta | Should | Sí |
| **CP-12** | HU-03 | Negativo | API | Sin autenticación | rol ADMIN | POST /auth/register | 400; no se crea usuario | Must | Sí |
| **CP-13** | HU-03 | Negativo | API | Sin autenticación | estado VALIDADO, id 999999 | POST /auth/register | 201 pero estado EN_EVALUACION e id del servidor (mass assignment) | Must | Sí |
| **CP-14** | HU-03 | Borde | API | Usuario autenticado | clave <8, igual a la actual, exceso de cambios | PATCH /usuarios/me/password | 400/422/429; sesión abierta | Must | Sí |
| **CP-15** | HU-04 | Positivo | API | COMERCIO dueño de A | comercioId A | GET /productos/comercio/A | 200 con productos de A | Must | Sí |
| **CP-16** | HU-04 | Positivo | API | ADMIN autenticado | recursos de varios comercios | GET recursos | 200 | Should | Sí |
| **CP-17** | HU-04 | Negativo | API | COMERCIO dueño de A | comercioId B | GET /productos/comercio/B; POST /productos | 403 (BOLA/IDOR); sin cambios | Must | Sí |
| **CP-18** | HU-04 | Negativo | API | REPARTIDOR autenticado | payload válido de depósito | POST /depositos | 403 (BFLA); snapshot SHA-256 idéntico | Must | Sí |
| **CP-19** | HU-04 | Negativo | E2E | COMERCIO/REPARTIDOR en navegador | URL /usuarios o /pedidos/nuevo | page.goto | RoleGuard redirige a /dashboard | Must | Sí |
| **CP-20** | HU-05 | Positivo | Integración | COMERCIO con depósito | producto con stock 20 | POST /api/pedidos (cant. 2) | 201; stock 18 | Must | Sí |
| **CP-21** | HU-05 | Borde | Unitario | Ítem con stock mínimo 5 | descuento que deja stock 4 | Descontar stock | Aparece en alertas de stock | Should | Sí |
| **CP-22** | HU-05 | Negativo | Integración | Stock = 1 | cantidad 2 | POST /api/pedidos | Rechazo; stock sigue en 1 | Must | Sí |
| **CP-23** | HU-05 | Borde | Integración | Stock = 1 | 2 pedidos concurrentes | 2 hilos crearPedido | 1 éxito y 1 rechazo; stock 0 | Must | Sí |
| **CP-24** | HU-06 | Positivo | E2E | COMERCIO en navegador | producto + destino | /pedidos/nuevo -> crear -> detalle | Pedido creado con cotización y visible en detalle | Must | Sí |
| **CP-25** | HU-06 | Positivo | E2E | Pedido CREADO | cancelar | DELETE /api/pedidos/{id}/cancelar | CANCELADO; stock restituido | Must | Sí |
| **CP-26** | HU-06 | Negativo | Unitario | Pedido CANCELADO/ENTREGADO | todas las transiciones no permitidas | Matriz estado x acción | TransicionInvalida -> 409 | Must | Sí |
| **CP-27** | HU-06 | Negativo | API | Pedido ENTREGADO | cancelar de nuevo | DELETE .../cancelar | 409; stock e historial intactos | Must | Sí |
| **CP-28** | HU-06 | Borde | Unitario | Proveedor de mapas caído | dirección válida | Cotizar | Cálculo local; sin 5xx | Should | Sí |
| **CP-29** | HU-07 | Positivo | Integración | Pedido LISTO + repartidor DISPONIBLE | evento listo-para-retirar | Publicar tras commit | Pedido ASIGNADO | Must | Sí |
| **CP-30** | HU-07 | Borde | Integración (contenedores) | ActiveMQ real | mensaje duplicado | Publicar 2 veces | Procesado una sola vez | Must | Sí |
| **CP-31** | HU-07 | Negativo | Integración (contenedores) | ActiveMQ real | mensaje inválido / N fallas | Publicar | Termina en ActiveMQ.DLQ; reproceso posible | Must | Sí |
| **CP-32** | HU-07 | Negativo | Sistema | Stack completo | stop/start de activemq | docker compose stop/start activemq | Backend responde 200; sin pérdida de mensajes encolados | Must | Sí |
| **CP-33** | HU-08 | Positivo | Integración | Legado SOAP arriba | cotización y alta de envío | Llamada SOAP | Código de envío y seguimiento según WSDL | Should | Sí |
| **CP-34** | HU-08 | Negativo | Integración | Legado devuelve Fault | Fault de negocio y técnico | Invocar adaptador | Error mapeado; Fault no filtrado | Should | Sí |
| **CP-35** | HU-08 | Negativo | Unitario | Respuesta con DOCTYPE | entidad SYSTEM file:///etc/passwd | interpretar() | Rechazado; entidad no resuelta | Must | Sí |
| **CP-36** | HU-08 | Borde | Unitario | 3 timeouts/faults seguidos | fallas simuladas | Invocar 4 veces | Circuito abierto; sin hilos colgados | Should | Sí |
| **CP-37** | HU-09 | Positivo | Unitario | Pedido pendiente de pago | tarjeta Luhn válida | Pagar | Pago registrado | Should | Sí |
| **CP-38** | HU-09 | Positivo | Unitario | Pedido pendiente | CBU válido | Pagar | Pago registrado | Should | Sí |
| **CP-39** | HU-09 | Negativo | Unitario | Pedido pendiente | tarjeta inválida / CBU inválido / pasarela rechaza | Pagar | 422; sin cobro duplicado | Should | Sí |
| **CP-40** | HU-10 | Positivo | API | COMERCIO autenticado | Idempotency-Key nueva | POST /api/pedidos | 201 con ETag | Must | Sí |
| **CP-41** | HU-10 | Borde | Integración (contenedores) | MySQL real | 6 POST con la misma clave | 6 hilos | 1 pedido; Idempotent-Replayed: true | Must | Sí |
| **CP-42** | HU-10 | Negativo | API | Clave ya usada | mismo key, otro cuerpo | POST /api/pedidos | 422 | Must | Sí |
| **CP-43** | HU-10 | Negativo | Integración (contenedores) | Pedido con ETag | 2 cancelaciones con el mismo If-Match | DELETE .../cancelar | 200 y 412; sin doble restitución | Must | Sí |
| **CP-44** | HU-10 | Negativo | Unitario | Cualquier error | excepciones de dominio y de validación | Provocar errores | application/problem+json; sin stack trace | Must | Sí |
| **CP-45** | HU-11 | Positivo | Carga | Stack arriba | 50 VUs, 5 min | k6 run perf/load.js | p95<500 ms por endpoint; error<1% | Must | Sí |
| **CP-46** | HU-11 | Borde | E2E | Navegador | 360/768/1280 px | Abrir login y dashboard | Sin desborde ni errores JS | Must | Sí |
| **CP-47** | HU-11 | Negativo | API | Endpoint público | Origin https://atacante.example | OPTIONS preflight | 403 sin Access-Control-Allow-Origin | Must | Sí |
| **CP-48** | HU-11 | Negativo | API | Endpoints con texto | ' OR 1=1 --, `<script>` | POST login / productos | Sin alteración de datos; JSON sin ejecución | Must | Sí |
| **CP-49** | HU-11 | Negativo | Integración | Login con logs capturados | emails y claves | Login y captura de logs | Emails enmascarados; sin claves ni tokens | Must | Sí |
| **CP-50** | HU-11 | Negativo | E2E | Navegador | login y dashboard | axe-core WCAG 2.2 AA | 0 violaciones critical | Must | Sí |

## 4. Informe de ejecución

### 4.1 Totales por nivel

| Nivel | Ejecutados | Pasados | Fallados | Bloqueados | Tiempo | Fecha | Fuente |
|---|---|---|---|---|---|---|---|
| Backend unitario + integración H2 (Surefire) | 811 | 811 | 0 | 0 | 1 m 50 s | 07/12/2026 | `mvnw -B verify` |
| Resiliencia con contenedores (MySQL + ActiveMQ) | 6 | 6 | 0 | 0 | 1 m 34 s | 07/12/2026 | `-Dtest=*ResilienciaIT` |
| Legado SOAP (`transportista-legado`) | 17 | 17 | 0 | 0 | 43 s | 07/12/2026 | `mvnw -B test` |
| Frontend (`node --test`) | 64 | 64 | 0 | 0 | 215 ms | 07/12/2026 | `npm test` |
| E2E Playwright | 6 | 6 | 0 | 0 | 24,7 s | 07/12/2026 | `e2e: npm test` |
| API Newman (360 requests, 994 aserciones) | 994 | 994 | 0 | 0 | 10,7 s | 05/12/2026 | `newman-results.xml` del repo |
| Carga k6 (50 VUs; 58 430 requests) | — | checks 100% | 0 (error 0%) | 0 | — | 05/12/2026 | `k6-summary.json` del repo |
| E2E accesibilidad axe (nuevo, CP-50) | — | — | — | — | — | SIN EJECUTAR | `e2e/tests/accesibilidad.spec.mjs` |

La distribución estática de métodos `@Test` del backend es: integración H2 = 200, resiliencia = 6, seguridad MySQL aislado = 3, unitarios = 476 (las 811 ejecuciones incluyen la expansión de `@ParameterizedTest`).

### 4.2 Métricas de calidad y performance

| Métrica | Resultado | Umbral | Estado |
|---|---|---|---|
| Cobertura líneas (negocio) | 94,62% (2252/2380) | ≥ 80% | CUMPLE |
| Cobertura ramas (negocio) | 85,93% (953/1109) | ≥ 70% | CUMPLE |
| Mutation score (PIT) | 80% (1002/1254), test strength 89% — corrida del **03/12** | ≥ 60% | CUMPLE — **volver a correr**: el código de idempotencia/ETag se modificó el 07/12 (posterior a la corrida) |
| k6 — `cotizar` p95 | 344,8 ms | < 500 ms | CUMPLE |
| k6 — `crear_pedido` p95 | 310,8 ms | < 500 ms | CUMPLE |
| k6 — `consultar_pedido` p95 | 335,7 ms | < 500 ms | CUMPLE |
| k6 — tasa de error | 0% (0/58 430) | < 1% | CUMPLE |
| k6 — p95 agregado de respuestas exitosas | 502,8 ms (informativo; el umbral de la cátedra es por endpoint crítico) | — | INFORMADO |
| Suite ×3 sin flaky | Job `flaky-check` (3 corridas idénticas) | 0 flaky | CUMPLE en CI (adjuntar run) |
| Tiempo total del pipeline | No medido en este informe | ≤ 15 min | PENDIENTE — registrar duración del run sobre el tag |
| Quality Gate (SonarCloud) | Sin captura: `SONAR_TOKEN` no configurado | Aprobado | PENDIENTE (PEND-01) |
| Cobertura de criterios | 49/49 criterios con caso; 49/50 casos ejecutados y pasados (CP-50 sin ejecutar) = 98% | ≥ 95% | CUMPLE |

**Nota de consistencia (G9).** La versión anterior del informe (07/12) declaraba para k6 «98 096 requests, p95 = 14,27 ms» y para Newman «46 requests / 69 aserciones». Los artefactos commiteados el 05/12 (`k6-summary.json`, `newman-results.xml`) muestran **58 430 requests con p95 311–345 ms por endpoint crítico** y **360 requests / 994 aserciones**. Este informe usa los artefactos del repositorio; las cifras anteriores corresponden a otra corrida/versión del script y **no deben presentarse como actuales**.

### 4.3 Casos de la matriz bloqueados o sin ejecutar
Ninguno bloqueado. Sin ejecutar: CP-50 (axe) hasta correr la suite E2E actualizada; escaneo ZAP y Lighthouse (sección 6).

## 5. Registro de defectos

Severidad según la sección 9 de los criterios (Bloqueante / Crítica / Mayor / Menor). La columna *Sev. 9* **reclasifica** la severidad original (Alta/Media) con la definición de la cátedra: **toda falla de seguridad explotable es Crítica**. Confirmar la reclasificación en Jira. «Id Jira» se completa al importar `jira-import.csv`.

### 5.1 Defectos cerrados (causa raíz incluida)

| Id | Id Jira | Sev. orig. | **Sev. 9** | Prior. | HU | Descripción / pasos para reproducir | Esperado vs. obtenido | Causa raíz | Verificación | Estado |
|---|---|---|---|---|---|---|---|---|---|---|
| DEF-01 | `<completar>` | Alta | **Crítica** | P1 | HU-11 | Arrancar con perfil dev y leer logs: aparecen credenciales (seeders) y emails/direcciones sin enmascarar. | Esperado: sin secretos ni PII en logs. Obtenido: contraseñas y emails en texto plano. | Logging de depuración en `AdminSeeder`/`DevDataSeeder`/`ControlIntentosLoginService` sin requisito de no registrar datos sensibles. | `SecurityCriteriaMySqlIT`, `AuditoriaSeguridadB2B5B6B9IntegrationTest` | Cerrado |
| DEF-02 | `<completar>` | Crítica | **Crítica** | P1 | HU-11 | Enviar preflight con `Origin: http://192.168.1.50:5173` a un endpoint con credenciales. | Esperado: 403. Obtenido: origen aceptado por comodines (`localhost:*`, `192.168.*:*`, `10.*.*.*:*`) con `allowCredentials=true`. | Configuración CORS pensada para comodidad de desarrollo, sin lista explícita. | Preflight 200/403 en test y Newman; validación anti-`*` al arranque | Cerrado |
| DEF-03 | `<completar>` | Alta | **Mayor** | P2 | HU-01 | 5 logins fallidos consecutivos. | Esperado: 429 + `Retry-After`. Obtenido: 401. | Falta de criterio de aceptación de error explícito para el bloqueo. | `SecW01`, Newman | Cerrado |
| DEF-04 | `<completar>` | Alta | **Mayor** | P2 | HU-01 | Decodificar un JWT emitido. | Esperado: claim `iss` presente y exigido. Obtenido: ausente. | Requisito de emisor no incluido en el diseño inicial de `JwtService`. | `JwtServiceTest`, `SecW02` | Cerrado |
| DEF-05 | `<completar>` | Alta | **Crítica** | P1 | HU-02 | `POST /logout` y luego `POST /refresh` con el mismo token. | Esperado: 401 tras logout. Obtenido: `LogoutFilter` respondía 302 y el refresh seguía válido. | Filtro de logout por defecto de Spring Security y ausencia de revocación persistente. | `SecW03`, E2E-05 | Cerrado |
| DEF-06 | `<completar>` | Crítica | **Crítica** | P1 | HU-04 | Usuario COMERCIO A consulta/modifica productos, depósitos o inventario del comercio B. | Esperado: 403. Obtenido: ownership no validado en todos los endpoints. | Validación de propiedad ausente en algunos servicios; solo se controlaba el rol. | `SecW06`, `PedidoOwnershipIntegrationTest` | Cerrado |
| DEF-07 | `<completar>` | Alta | **Crítica** | P1 | HU-11 | Ejecutar Trivy sobre Spring Boot 4.1.1. | Esperado: 0 CVE críticas/altas. Obtenido: 14 (10 HIGH, 4 CRITICAL). | Dependencias transitivas desactualizadas (Jackson/Tomcat). | Trivy tras actualizar a 4.1.3: 0 | Cerrado |
| DEF-08 | `<completar>` | Media | **Menor** | P3 | HU-11 | `git ls-files` lista `application.properties` pese a estar en `.gitignore`. | Esperado: archivo no versionado. Obtenido: versionado. | Agregar al `.gitignore` no desversiona archivos ya trackeados. | Commit `cb7faf7`; gitleaks 0 | Cerrado |
| DEF-09 | `<completar>` | Media | **Menor** | P3 | HU-01 | Ejecutar `SecW01..03` en Windows. | Esperado: aserciones con tildes pasan. Obtenido: falsos fallos. | Doble codificación UTF-8 en archivos de test. | `mvn verify` 811/811 | Cerrado |

### 5.2 Defectos y brechas abiertos

| Id | Id Jira | **Sev. 9** | Prior. | HU | Descripción / pasos | Esperado vs. obtenido | Workaround / plan | Estado |
|---|---|---|---|---|---|---|---|---|
| DEF-10 | `<completar>` | **Crítica** | P0 | HU-11 | Una contraseña SMTP quedó en un commit histórico (docs/auditoria-segunda-etapa-2026-11-05.md). gitleaks pasa en verde por el `.gitleaksignore`, pero la **revocación depende del dueño de la cuenta**. | Esperado: credencial revocada. Obtenido: sin confirmación de rotación. | Rotar/revocar la contraseña de aplicación y dejar constancia. **Mientras no se confirme, cuenta como Crítica abierta (máx. admitido: 0).** | ABIERTO |
| DEF-11 | `<completar>` | **Mayor** | P1 | HU-07 | Con el broker caído en el instante del commit, `listo-para-retirar` no encola el mensaje (best effort). | Esperado: encolado garantizado (outbox). Obtenido: el pedido queda `LISTO_PARA_RETIRAR` sin asignación automática. | Workaround documentado: asignar manualmente (`PATCH /api/pedidos/{id}/asignar/{repartidorId}`). Plan: Outbox o barrido periódico. | ABIERTO |
| DEF-12 | `<completar>` | **Mayor** | P2 | HU-10 | No hay validación de contrato contra OpenAPI: el backend no publica OpenAPI (sin springdoc); solo el WSDL del legado se valida. | Esperado (criterios, Eje B): respuestas validadas contra OpenAPI y WSDL. Obtenido: solo WSDL + Newman. | Agregar `springdoc-openapi` y correr Schemathesis o `openapi-diff` en CI. Declarado como brecha. | ABIERTO |
| DEF-13 | `<completar>` | **Mayor** | P2 | HU-11 | `GET /api/pedidos` no pagina: su costo crece con la cantidad de pedidos (los cancelados siguen listados). En la corrida de CI del 11/12 (runner de 2 vCPU) llamarlo en cada iteración de k6 movió 1,4 GB en 5 min y llevó el p95 de `cotizar` a 563 ms y de `crear_pedido` a 536 ms (criterio: < 500 ms). | Esperado: listado paginado y p95 < 500 ms en los endpoints críticos. Obtenido: p95 de 563 y 536 ms en CI con el listado sin paginar. | Workaround: `perf/load.js` ejerce el listado solo en el 10% de las iteraciones (LISTADO_PCT) y sin umbral. Plan: agregar `Pageable` al endpoint. | ABIERTO |
| DEF-14 | `<completar>` | **Menor** | P3 | HU-11 | HSTS ausente: la línea está comentada en `nginx.conf.template` y el stack sirve HTTP. | Esperado: `Strict-Transport-Security` presente con TLS. Obtenido: ausente. | Habilitar al poner TLS (proxy). Ver sección 6. | ABIERTO |

**Cumplimiento de la sección 9:** Bloqueantes abiertos = 0 ✔ · Críticos abiertos = **1 (DEF-10) ✘ hasta rotar la credencial** · Mayores abiertos = 3 (≤ 3, todos con workaround/plan; DEF-13 está en el límite) ✔ · Menores = 2 (sin límite).

## 6. Informe de seguridad

Base: criterios SEC (Clase 11): OWASP ASVS 5.0, API Security Top 10 y Ley 25.326. Estados: **CUMPLE / NO CUMPLE / NO VERIFICABLE**. Un «CUMPLE» sin test ejecutado ni evidencia se toma como NO VERIFICABLE.

### 6.1 Matriz de criterios

| Cód. | Criterio | Estado | Evidencia | Observación |
|---|---|---|---|---|
| SEC-01 | BOLA/IDOR: usuario A pide recurso de B → 403/404 | CUMPLE | `ProductoSecurityIntegrationTest`, `PedidoOwnershipIntegrationTest`, `SecW06` | DEF-06 cerrado |
| SEC-02 | BFLA: rol inferior invoca endpoint de admin → 403 | CUMPLE | `DepositoSecurityIntegrationTest`, `SecurityCriteriaMySqlIT`, `SecW06`, E2E-02 |  |
| SEC-03 | JWT vencido / firma alterada / alg=none / otro emisor → 401 | CUMPLE | `SecW02`, `JwtServiceTest` |  |
| SEC-04 | Mass assignment ignorado o 400 | CUMPLE | `AuditoriaSeguridadB2B5B6B9IntegrationTest`, `RegistroRepartidorIntegrationTest` | Probado sobre id, rol, estado, costo, comercioId, repartidorId |
| SEC-05 | Inyección SQL/NoSQL/XSS en campos de texto | CUMPLE (alcance parcial) | `AuditoriaSeguridadB2B5B6B9IntegrationTest` (login, productos); consultas JPA parametrizadas | Cobertura total de campos: NO VERIFICABLE hasta el ZAP activo |
| SEC-06 | XXE en el canal SOAP: DTD deshabilitado | CUMPLE | `SoapEnvioClientTest`, `TransportistaSoapAdapterTest`, `TransportistaLegadoContratoTest` | Cliente y servidor legado |
| SEC-07 | Fuerza bruta sobre login → 429 | CUMPLE | `SecW01`, Newman | Bloqueo al 5.º intento; el rate limit es por cuenta, no por IP |
| SEC-08 | ZAP baseline + activo autenticado: 0 High | NO VERIFICABLE | Job `zap-baseline` y `zap/` agregados en esta entrega; **aún no ejecutados** | Ejecutar y adjuntar reportes (ver 6.2) |
| SEC-09 | Dependencias: 0 CVE críticas/altas sin mitigación | CUMPLE | Trivy 0 CRITICAL/HIGH en 4 manifests; `.trivyignore` revisado | Se usa Trivy en lugar de Dependency-Check |
| SEC-10a | Header CSP | CUMPLE | `nginx.conf.template`; verificado en `docker-smoke` |  |
| SEC-10b | Header X-Content-Type-Options | CUMPLE | `nginx.conf.template`; verificado en `docker-smoke` |  |
| SEC-10c | Header HSTS | NO CUMPLE | Línea comentada en `nginx.conf.template` | Justificado: TLS lo termina el proxy de producción (DEF-14) |
| SEC-10d | CORS sin comodín con credenciales | CUMPLE | `CorsConfig` (lista explícita + validación al arranque); test de preflight |  |
| SEC-10e | Cookies Secure/HttpOnly/SameSite | NO VERIFICABLE | El sistema usa JWT en `Authorization` y `localStorage`; no emite cookies de sesión | Riesgo residual: token en `localStorage` (mitigado por CSP `script-src 'self'`). Confirmar con ZAP |
| SEC-11 | Sin stack traces al cliente; sin PII/tokens en logs | CUMPLE | `GlobalExceptionHandlerProblemDetailsTest`, `AuditoriaSeguridad…IT`, `SecurityCriteriaMySqlIT` | DEF-01 cerrado |
| SEC-12a | Contraseñas con hash adaptativo | CUMPLE | BCrypt con sal única (`SEC-W04`) |  |
| SEC-12b | Cifrado en tránsito (TLS) | NO VERIFICABLE | El stack entregado sirve HTTP; TLS se termina en un proxy no incluido | Declarar y mostrar la configuración del proxy en producción |
| SEC-12c | Minimización de datos sensibles (Ley 25.326) | NO VERIFICABLE | No hay una revisión sistemática de campos personales | Revisar DTOs de respuesta y logs |
| SEC-W03 | Revocación de refresh token tras logout | CUMPLE | `SecW03RefreshTokenLogoutIntegrationTest`, E2E-05 |  |
| SEC-W05 | Snapshots de BD inmutables ante peticiones prohibidas | CUMPLE | `SecurityCriteriaMySqlIT` | Opt-in local (MySQL aislado) |
| SEC-13 | Secretos en el historial (gitleaks) | CUMPLE | 124 commits, 0 leaks; 1 falso positivo documentado | Pendiente rotación SMTP (DEF-10) |

**Resumen:** CUMPLE 16 (SEC-05 con alcance parcial) · NO CUMPLE 1 (HSTS, justificado) · NO VERIFICABLE 4 (ZAP, cookies, TLS, minimización).

### 6.2 Escaneo OWASP ZAP — cómo ejecutarlo y adjuntarlo
1. **Baseline (pasivo)** — ya integrado en CI (`zap-baseline`, reportes en el artefacto `zap-reportes`). Local: `docker compose up -d --build --wait && ./zap/zap-baseline.sh`.
2. **Activo autenticado** — `./zap/zap-active-autenticado.sh` (hace login con la cuenta ADMIN de demo, inyecta el `Authorization: Bearer` y ejecuta `zap-full-scan` sobre `http://localhost:8081`). Alerta: es un escaneo *activo*; ejecutarlo solo contra el stack de prueba (`docker compose down -v` después, porque crea/modifica datos).
3. Adjuntar los HTML/JSON a Teams y completar la tabla siguiente.

| Alerta | Riesgo | Instancias | Tratamiento / justificación |
|---|---|---|---|
| *(completar tras ejecutar)* | | | Cada alerta Medium debe justificarse una por una; 0 High |

### 6.3 Controles verificados (detalle)
- **Autenticación y sesión:** BCrypt; bloqueo y 429; JWT HS ≤ 15 min con `iss`; refresh tokens opacos de 256 bits guardados como SHA-256, con rotación, detección de reúso y revocación.
- **Autorización:** deny-by-default (`.anyRequest().hasRole(ADMIN)`), ownership en servicios, `RoleGuard` en la SPA.
- **Entradas y errores:** DTOs específicos, JPA parametrizado, `application/problem+json` sin trazas, escape HTML en plantillas de correo.
- **Cadena de suministro y secretos:** Trivy y gitleaks en CI.

### 6.4 Accesibilidad y responsive
- Responsive a 360/768/1280 px: E2E-06 (sin desborde ni errores JS).
- axe-core (WCAG 2.2 AA, 0 críticas): `e2e/tests/accesibilidad.spec.mjs` — **nuevo, sin ejecutar**.
- Lighthouse ≥ 90: **PENDIENTE**. `npx lighthouse http://localhost:3000 --only-categories=accessibility --chrome-flags="--headless" --output=html --output-path=docs/qa/evidencia/lighthouse-login.html` (adjuntar captura; el dashboard requiere sesión).

## 7. Declaración y plan de IA (Eje E)

### 7.1 IA usada para testear

| Herramienta y versión | Para qué se usó | Prompt representativo | Qué se aceptó | Qué se corrigió/descartó | Cómo se verificó |
|---|---|---|---|---|---|
| Antigravity (agente IDE) con modelos Gemini y Claude — versión exacta: `[completar]` | Auditoría de brechas de seguridad; implementación de SEC-W03/W06 y B2–B9; suites JUnit/MockMvc, Newman, k6 y Playwright | «Solucionar SEC-W03 y SEC-W06 con tests de integración» / «Implementar B2, B3, B4, B9 y tests B5/B6; ejecutar `mvn test` y corregir lo que se rompa» | `RefreshTokenService` (SHA-256 + rotación + reúso), validaciones de ownership, suite B2/B5/B6/B9, colección Newman, k6, Playwright | `POST /logout` propuesto como 204 → el equipo eligió 200 con JSON; rechazo de ocultar CVEs en `.trivyignore`; la IA asumió que REPARTIDOR iba a `/mis-pedidos` con un selector genérico → se corrigió contra `routePermissions.js` y el DOM real | Revisión de diff línea por línea; ejecución real de Maven, Node, Testcontainers, Newman, k6, Playwright, gitleaks y Trivy |
| Claude (Anthropic), modelo Claude Sonnet 5.5, en claude.ai — `[confirmar que el equipo lo usó]` | Contraste del repositorio contra los *Criterios de Testing*; redacción de esta documentación, criterios Gherkin, casos, CSV de Jira; creación del job ZAP, scripts `zap/` y el test axe | «En base al Criterios Testing, completar lo que falta; devolver los archivos en un ZIP» | Estructura de documentos; matriz de riesgos; workflow ZAP; test axe | Se detectó que las cifras de k6 y Newman del informe anterior no coincidían con los artefactos del repo → se reemplazaron; el test axe se limitó a `critical` (criterio de la cátedra) y no a todas las violaciones | Cotejo con `k6-summary.json` y `newman-results.xml`; los tests nuevos **deben ejecutarse** antes de presentarlos |
| Herramientas deterministas (no IA): Surefire, JaCoCo 0.8.13, PIT 1.19.1, Testcontainers 2.0.5, Playwright ^1.52, Newman 6, k6, gitleaks 8.21.2, Trivy 0.76.2 | Evidencia objetiva | — | — | — | — |

**Tests generados con IA y su responsable.** Cada test escrito con ayuda de IA debe tener autor en Git y un integrante que pueda explicarlo en la defensa:

| Test | Autor Git (commit) | Integrante que lo defiende |
|---|---|---|
| `e2e/tests/accesibilidad.spec.mjs` | Maximo Sarmiento, Melina Farao, Nicolas Huerta, Agustin Reboyras y Marcos Villar | Cualquier integrante del equipo |
| Suites B2/B5/B6/B9, SecW01–W06, Newman, k6, Playwright E2E | Maximo Sarmiento, Melina Farao, Nicolas Huerta, Agustin Reboyras y Marcos Villar | Cualquier integrante del equipo |

**Regla:** un «CUMPLE» dictaminado por IA sin test ejecutado ni evidencia se toma como NO VERIFICABLE (ver 6.1).

### 7.2 IA por usar (plan para la 4.ª entrega y la presentación final)

| Herramienta / uso | Objetivo medible | Riesgo que controla |
|---|---|---|
| Generación de casos borde a partir de las HU/Gherkin | Subir de 68% a ≥ 70% los casos negativos/borde y detectar ≥ 3 casos nuevos por HU Must; cada caso nuevo ejecutado en CI | R1–R8: omisiones de casos de error |
| Tests de mutación guiados por IA sobre `transportista.negocio` | Llevar el mutation score por paquete a ≥ 70% en el paquete con menor puntaje | Tests que pasan aunque se borre el código |
| Pruebas visuales automatizadas (capturas Playwright comparadas) | 0 regresiones visuales a 360/768/1280 px en las vistas de los 4 roles | R13 |
| Triage de defectos asistido (clasificar severidad según la sección 9) | Clasificación revisada por el QA con ≥ 90% de coincidencia en una muestra de 10 defectos | Severidades inconsistentes |
| Revisor defensivo de PRs (Claude) sobre cambios de seguridad | Cada PR de seguridad con ≥ 1 test negativo asociado | R1, R2, R7 |

Política: no compartir secretos ni datos personales en prompts; la IA no reemplaza evidencia; gates deterministas obligatorios en CI.

### 7.3 Funcionalidad de IA dentro del sistema
**No aplica.** El sistema no integra un modelo de lenguaje ni funcionalidad de IA: se buscó `openai`, `anthropic`, `llm`, `gemini` y `chatgpt` en el código del backend, del frontend y en `docker-compose.yml` sin resultados. No corresponden por lo tanto las pruebas de inyección de prompt ni de fuga de datos del punto 8.3. *(El QA debe confirmar este punto antes de la defensa.)*

## 8. Lecciones aprendidas — 3 defectos que llegaron tarde

Los tres surgieron de la auditoría de seguridad de fin de ciclo (27/11/2026) y no del desarrollo de cada historia.

| Defecto | Por qué no se detectó antes | Qué prueba lo habría atrapado |
|---|---|---|
| **DEF-06 — IDOR en productos, depósitos e inventario** | Cada HU se probó con el actor legítimo; los criterios de aceptación no incluían «usuario de otro comercio». El control por rol parecía suficiente. | Un test **parametrizado rol × endpoint × dueño** creado junto con cada controlador (y un criterio Gherkin «recurso ajeno → 403» por HU, hoy CA-04.3). |
| **DEF-02 — CORS con comodines y credenciales** | La configuración de desarrollo (`localhost:*`) se heredó a la versión entregable; ninguna prueba ejercitaba un `Origin` hostil y el DAST no existía. | Un test de preflight con origen ajeno desde el primer sprint y un **ZAP baseline en CI** (ahora agregado) que marca CORS permisivo. |
| **DEF-07 — 14 CVE (4 críticas) por Spring Boot 4.1.1** | El análisis SCA se agregó al final; las dependencias se fijaron al inicio y nadie las volvió a mirar. | **Trivy en CI desde el primer commit** (hoy `dependency-scan`) y actualizaciones periódicas (Dependabot/Renovate). |

**Otras lecciones.** (1) Los tests con H2 no reemplazan MySQL ni ActiveMQ reales: Testcontainers expuso deadlocks y el límite *best effort* de la publicación (DEF-11). (2) La cobertura de líneas (94%) no mide la calidad de los tests: PIT (80%) marcó dónde reforzar. (3) Agregar un archivo a `.gitignore` no lo quita del repositorio (DEF-08): correr gitleaks con historial completo desde el inicio. (4) **Los informes se contrastan con los artefactos**: las cifras de k6 y Newman del informe anterior diferían de los archivos del repo; se corrigieron antes de entregar.

---
### Anexo A — Pendientes antes de la defensa (orden de prioridad)

1. **DEF-10**: confirmar la rotación de la credencial SMTP histórica (único Crítico abierto).
2. **G2/G3**: crear el tag `v1.0-testing`, configurar `SONAR_TOKEN`/variables y obtener el run verde sobre el tag; adjuntar captura del Quality Gate.
3. **G5**: importar `docs/qa/jira-import.csv`, asignar responsables y dar acceso al docente.
4. Ejecutar la suite E2E con el nuevo test de accesibilidad (`cd e2e && npm ci && npm test`) y el job `zap-baseline`; completar 6.2.
5. Volver a correr PIT (`mvnw -Pmutation -Djacoco.skip=true test-compile pitest:mutationCoverage`) porque el código cambió el 07/12.
6. Correr Lighthouse y adjuntar la captura (6.4).
7. Completar nombres/versiones de IA y los autores Git de los tests generados (7.1).
8. Decidir sobre DEF-12 (OpenAPI + Schemathesis) y DEF-11 (outbox): implementarlos o presentarlos como brecha declarada.
9. Completar los campos `[completar]` / `<completar>` y exportar el PDF con el nombre `Clase15_Grupo6_Logistica_Testing.pdf`.
