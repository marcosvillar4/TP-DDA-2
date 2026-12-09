# LogiRed — Criterios de aceptación (Gherkin) por Historia de Usuario

> Eje A de *Criterios de Testing — Clase 15*. Cada HU tiene como mínimo 3 criterios (**feliz**, **alternativo**, **error**) y, si integra un sistema externo, un criterio ante **falla del sistema externo**. Todos son medibles: sin «rápido», «correctamente» ni «amigable».
> Los IDs `CA-xx.y` son los que usa la matriz de trazabilidad (`Clase15_Grupo_LogiRed_Testing.md`, sección 2).

---

## HU-01 · Autenticación, bloqueo por fuerza bruta y vigencia de sesión — Must

```gherkin
# CA-01.1 (feliz)
Escenario: Login válido emite un JWT de vida corta
  Dado un usuario COMERCIO en estado VALIDADO
  Cuando envía POST /auth/login con credenciales correctas
  Entonces recibe 200, un token con iss "logired-api" y exp - iat <= 900 s, y un refreshToken

# CA-01.2 (alternativo)
Escenario: Login correcto tras 4 fallos reinicia el contador
  Dado un usuario VALIDADO con 4 intentos fallidos consecutivos
  Cuando envía POST /auth/login con la clave correcta
  Entonces recibe 200 y el contador de intentos vuelve a 0

# CA-01.3 (error)
Escenario: Quinto intento fallido bloquea la cuenta
  Dado un usuario VALIDADO con 4 intentos fallidos
  Cuando envía el quinto POST /auth/login con clave incorrecta
  Entonces recibe 429 con cabecera Retry-After: 900 y el usuario queda BLOQUEADO

# CA-01.4 (error)
Escenario: Token manipulado es rechazado
  Dado un JWT vencido, con firma alterada, con alg=none o de otro emisor
  Cuando se envía en Authorization: Bearer a GET /usuarios/me
  Entonces la respuesta es 401 en todos los casos

# CA-01.5 (error, anti-enumeración)
Escenario: Usuario inexistente y clave errónea no se distinguen
  Cuando se envía POST /auth/login con un email inexistente y luego con un email existente y clave errónea
  Entonces ambas respuestas son 401 con el mismo mensaje
```

## HU-02 · Logout y rotación/revocación de Refresh Token — Must

```gherkin
# CA-02.1 (feliz)
Escenario: Refresh rota el token
  Dado una sesión con refreshToken vigente
  Cuando envía POST /auth/refresh
  Entonces recibe 200, un nuevo JWT y un refreshToken distinto del anterior

# CA-02.2 (alternativo)
Escenario: Logout revoca la sesión
  Dado una sesión activa
  Cuando envía POST /auth/logout con su refreshToken
  Entonces recibe 200 y el token queda revocado

# CA-02.3 (error)
Escenario: Refresh con token revocado
  Dado un refreshToken ya revocado por logout
  Cuando envía POST /auth/refresh
  Entonces recibe 401

# CA-02.4 (error, reúso)
Escenario: Reúso de un refreshToken ya rotado
  Dado un refreshToken que ya fue usado para rotar
  Cuando se vuelve a enviar
  Entonces recibe 401 y se revocan todas las sesiones del usuario
```

## HU-03 · Registro, validación administrativa y perfil/contraseña — Must

```gherkin
# CA-03.1 (feliz)
Escenario: Registro de repartidor
  Cuando un visitante envía POST /auth/register con rol REPARTIDOR y datos válidos
  Entonces recibe 201 y el usuario nace en estado EN_EVALUACION

# CA-03.2 (alternativo)
Escenario: Usuario autenticado edita su perfil
  Dado un usuario autenticado
  Cuando envía PATCH /usuarios/me con nombre y teléfono válidos
  Entonces recibe 200, los datos persisten y la respuesta no contiene la contraseña

# CA-03.3 (error)
Escenario: Registro como ADMIN
  Cuando un visitante envía POST /auth/register con rol "ADMIN"
  Entonces recibe 400 y no se crea ningún usuario

# CA-03.4 (error, mass assignment)
Escenario: Campos privilegiados en el alta se ignoran
  Cuando un visitante registra un REPARTIDOR enviando estado "VALIDADO" e id 999999
  Entonces el usuario se crea con estado EN_EVALUACION y un id asignado por el servidor

# CA-03.5 (error)
Escenario: Cambio de contraseña inválido
  Dado un usuario autenticado
  Cuando envía PATCH /usuarios/me/password con una clave de menos de 8 caracteres, igual a la actual o por encima del límite de cambios
  Entonces recibe 400, 422 o 429 y la sesión sigue abierta
```

## HU-04 · RBAC y propiedad de recursos (IDOR/BOLA/BFLA) — Must

```gherkin
# CA-04.1 (feliz)
Escenario: Un comercio accede a su propio recurso
  Dado un COMERCIO autenticado dueño del comercio A
  Cuando envía GET /productos/comercio/A
  Entonces recibe 200 con los productos de A

# CA-04.2 (alternativo)
Escenario: El ADMIN accede a recursos de cualquier comercio
  Dado un ADMIN autenticado
  Cuando consulta recursos de distintos comercios
  Entonces recibe 200

# CA-04.3 (error, BOLA/IDOR)
Escenario: Acceso al recurso de otro comercio
  Dado un COMERCIO autenticado dueño del comercio A
  Cuando envía GET /productos/comercio/B o POST /productos con comercioId B
  Entonces recibe 403 y no se modifica ninguna tabla

# CA-04.4 (error, BFLA)
Escenario: Rol no autorizado invoca endpoint de otro rol
  Dado un REPARTIDOR autenticado
  Cuando envía POST /depositos
  Entonces recibe 403 y el snapshot SHA-256 de las tablas no cambia

# CA-04.5 (error, UI)
Escenario: URL directa a vista restringida
  Dado un COMERCIO en el navegador
  Cuando navega a /usuarios
  Entonces es redirigido a /dashboard y la vista nunca se renderiza
```

## HU-05 · Comercios, depósitos, productos e inventario con alertas — Must

```gherkin
# CA-05.1 (feliz)
Escenario: Alta de producto con stock
  Dado un COMERCIO con depósito
  Cuando crea un producto con stock 20
  Entonces recibe 201 y el inventario muestra 20 unidades

# CA-05.2 (alternativo)
Escenario: Alerta al cruzar el stock mínimo
  Dado un ítem con stock mínimo 5 y stock 6
  Cuando se descuenta 2 unidades
  Entonces el stock queda en 4 y aparece en GET de alertas de stock

# CA-05.3 (error)
Escenario: Stock insuficiente
  Dado un ítem con stock 1
  Cuando se solicitan 2 unidades
  Entonces el pedido es rechazado y el stock sigue en 1

# CA-05.4 (borde, concurrencia)
Escenario: Dos pedidos simultáneos por la última unidad
  Dado un ítem con stock 1
  Cuando dos usuarios crean un pedido por 1 unidad al mismo tiempo
  Entonces exactamente uno tiene éxito y el stock final es 0 (nunca negativo)
```

## HU-06 · Ciclo de vida de pedidos, cotización, ruteo y State — Must

```gherkin
# CA-06.1 (feliz)
Escenario: Crear, consultar y entregar un pedido
  Dado un COMERCIO con stock disponible
  Cuando crea un pedido y el pedido recorre las transiciones válidas hasta ENTREGADO
  Entonces cada transición responde 200 y el historial registra cada estado

# CA-06.2 (alternativo)
Escenario: Cancelación restituye stock
  Dado un pedido CREADO que descontó 2 unidades
  Cuando se cancela con DELETE /api/pedidos/{id}/cancelar
  Entonces el pedido queda CANCELADO y el stock vuelve al valor inicial

# CA-06.3 (error)
Escenario: Transición inválida
  Dado un pedido CANCELADO o ENTREGADO
  Cuando se intenta cualquier transición no permitida
  Entonces recibe 409 y el stock y el historial no cambian

# CA-06.4 (falla de sistema externo)
Escenario: El proveedor de mapas no responde
  Dado un proveedor de mapas externo caído o sin respuesta
  Cuando se cotiza un envío
  Entonces se usa el cálculo local, el pedido se crea con cotización y no se devuelve 5xx
```

## HU-07 · Asignación asincrónica con ActiveMQ, reintentos y DLQ — Must

```gherkin
# CA-07.1 (feliz)
Escenario: Asignación automática
  Dado un pedido que pasa a LISTO_PARA_RETIRAR y un repartidor DISPONIBLE
  Cuando el consumidor procesa el evento tras el commit
  Entonces el pedido queda ASIGNADO

# CA-07.2 (alternativo)
Escenario: Mensaje duplicado
  Dado un mensaje ya procesado
  Cuando llega nuevamente
  Entonces se procesa una sola vez (una asignación, un historial)

# CA-07.3 (error)
Escenario: Mensaje inválido o que falla N veces
  Cuando el mensaje es inválido o agota los reintentos
  Entonces termina en ActiveMQ.DLQ y puede reprocesarse al haber repartidor

# CA-07.4 (falla de sistema externo)
Escenario: El broker se cae y se recupera
  Dado el stack en ejecución
  Cuando se detiene y se vuelve a iniciar el contenedor activemq
  Entonces el backend sigue respondiendo 200 en login, los mensajes ya encolados sobreviven y la operación del usuario no queda inconsistente
```

## HU-08 · Integración SOAP con transportista externo y Circuit Breaker — Should

```gherkin
# CA-08.1 (feliz)
Escenario: Alta de envío externo
  Dado un pedido de tipo EXTERNO y el legado SOAP disponible
  Cuando se cotiza y se crea el envío
  Entonces se obtiene código de envío y seguimiento conforme al WSDL

# CA-08.2 (alternativo)
Escenario: Fault de negocio
  Cuando el legado responde un Fault de negocio
  Entonces el cliente recibe un error de negocio mapeado y el Fault no se filtra crudo

# CA-08.3 (error)
Escenario: Entidad externa en la respuesta XML
  Cuando la respuesta contiene un DOCTYPE con entidad externa
  Entonces se rechaza, no se resuelve la entidad y el resultado es "transportista no disponible"

# CA-08.4 (falla de sistema externo)
Escenario: El legado no responde en 5 s
  Cuando hay 3 timeouts o faults consecutivos
  Entonces el circuit breaker se abre, se informa al usuario que el transportista no está disponible y no quedan hilos colgados
```

## HU-09 · Pagos de comercios y cobranzas de repartidores — Should

```gherkin
# CA-09.1 (feliz)
Escenario: Pago con tarjeta válida
  Dado un pedido pendiente de pago
  Cuando se paga con una tarjeta que cumple Luhn
  Entonces el pago queda registrado y el pedido figura pagado

# CA-09.2 (alternativo)
Escenario: Pago por CBU
  Cuando se paga con un CBU de 22 dígitos válido
  Entonces el pago queda registrado

# CA-09.3 (error)
Escenario: Medio de pago inválido o rechazado
  Cuando se paga con una tarjeta que no cumple Luhn, un CBU inválido o la pasarela rechaza
  Entonces recibe 422 y no se registra cobro duplicado
```

## HU-10 · Contratos API: Idempotency-Key, ETag/If-Match y Problem Details — Must

```gherkin
# CA-10.1 (feliz)
Escenario: POST con Idempotency-Key
  Cuando se envía POST /api/pedidos con una clave nueva
  Entonces recibe 201 y un ETag

# CA-10.2 (alternativo)
Escenario: POST repetido con la misma clave y el mismo cuerpo
  Cuando se repite el POST con la misma Idempotency-Key
  Entonces se crea un único pedido y la respuesta se repite con Idempotent-Replayed: true

# CA-10.3 (error)
Escenario: Misma clave con distinto cuerpo
  Cuando se envía la misma Idempotency-Key con otro cuerpo
  Entonces recibe 422

# CA-10.4 (error)
Escenario: ETag desactualizado
  Dado un pedido cuyo ETag cambió
  Cuando se envía una transición con If-Match viejo
  Entonces recibe 412 y no hay doble efecto

# CA-10.5 (error)
Escenario: Formato de errores
  Cuando cualquier endpoint devuelve un error
  Entonces el Content-Type es application/problem+json (RFC 9457) y no contiene stack trace
```

## HU-11 · Seguridad transversal, rendimiento y responsive — Must

```gherkin
# CA-11.1 (feliz)
Escenario: Carga sostenida
  Dado el stack levantado
  Cuando 50 usuarios concurrentes operan durante 5 min sobre cotizar, crear y consultar pedido
  Entonces p95 < 500 ms por endpoint y tasa de error < 1 %

# CA-11.2 (alternativo)
Escenario: Responsive
  Cuando se abre la aplicación a 360, 768 y 1280 px
  Entonces no hay desborde horizontal (scrollWidth - innerWidth <= 2 px) ni errores JS

# CA-11.3 (error, CORS)
Escenario: Origen no autorizado
  Cuando se envía un preflight con Origin https://atacante.example
  Entonces recibe 403 sin cabecera Access-Control-Allow-Origin

# CA-11.4 (error, inyección)
Escenario: SQLi y XSS
  Cuando se envían "' OR 1=1 --" y "<script>" en campos de texto
  Entonces no se altera ninguna consulta, la respuesta es application/json y no se ejecuta HTML

# CA-11.5 (error, logs)
Escenario: Datos personales en logs
  Cuando se registran eventos de login
  Entonces los emails aparecen enmascarados y ninguna contraseña ni token aparece en el log

# CA-11.6 (accesibilidad)
Escenario: Violaciones críticas de accesibilidad
  Cuando axe-core analiza login y dashboard con las reglas WCAG 2.2 AA
  Entonces hay 0 violaciones de impacto "critical"
```
