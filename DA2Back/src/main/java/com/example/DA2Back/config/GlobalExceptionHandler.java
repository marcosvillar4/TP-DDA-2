package com.example.DA2Back.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.example.DA2Back.Seguridad.excepcion.*;
import com.example.DA2Back.idempotencia.excepcion.ClaveIdempotenciaReutilizadaException;
import com.example.DA2Back.pedidos.excepcion.PrecondicionFallidaException;

import java.util.Arrays;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

/**
 * Manejador global de excepciones de la capa de presentacion.
 *
 * Mapea excepciones de negocio a respuestas HTTP estandarizadas,
 * evitando que los errores se propaguen como stack traces al cliente.
 *
 * Todas las respuestas de error usan el formato Problem Details (RFC 9457) con media type
 * application/problem+json; ver {@link ProblemDetails}.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(CambioPasswordInvalidoException.class)
    public ResponseEntity<Map<String, Object>> handleCambioPassword(CambioPasswordInvalidoException ex) {
        return problema(HttpStatus.BAD_REQUEST, ex.getMessage(), ProblemDetails.TYPE_BLANK,
                Map.of("code", ex.getCodigo()));
    }

    /** JSON mal formado, campos no permitidos o null explicito rechazado por el DTO. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        // No devolver el contenido del body ni los valores incluidos en la excepcion.
        return buildError(HttpStatus.BAD_REQUEST,
                "El cuerpo JSON contiene campos no permitidos o valores inválidos");
    }

    /**
     * Falla de @Valid en el body (ej. registro con campos faltantes) → 400.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(
            MethodArgumentNotValidException ex) {

        String mensaje = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .collect(Collectors.joining("; "));

        return buildError(
                HttpStatus.BAD_REQUEST,
                mensaje.isBlank() ? "Datos inválidos" : mensaje
        );
    }

    /**
     * IllegalArgumentException → 400 Bad Request
     * Ejemplo: email duplicado al registrar un comercio.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(
            IllegalArgumentException ex) {

        return buildError(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /**
     * Parametro de ruta o query con tipo invalido (p. ej. un estado que no existe) → 400.
     * El mensaje por defecto de Spring incluye nombres de clases internas del sistema;
     * se lo reemplaza por uno propio que solo indica el parametro y, si es un enum,
     * los valores permitidos.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex) {

        Class<?> requerido = ex.getRequiredType();
        String detalle = "";
        if (requerido != null && requerido.isEnum()) {
            detalle = ". Valores permitidos: " + Arrays.stream(requerido.getEnumConstants())
                    .map(Object::toString)
                    .collect(Collectors.joining(", "));
        }
        return buildError(HttpStatus.BAD_REQUEST,
                "El valor del parámetro '" + ex.getName() + "' no es válido" + detalle);
    }

    /**
     * Falta un parametro de query obligatorio → 400 (sin nombres de tipos internos).
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, Object>> handleMissingParameter(
            MissingServletRequestParameterException ex) {

        return buildError(HttpStatus.BAD_REQUEST,
                "Falta el parámetro obligatorio '" + ex.getParameterName() + "'");
    }

    /**
     * TransicionInvalidaPedidoException → 409 Conflict
     * Se lanza por el patrón State cuando se intenta una transición
     * no permitida en el ciclo de vida del pedido.
     */
    @ExceptionHandler(com.example.DA2Back.pedidos.excepcion.TransicionInvalidaPedidoException.class)
    public ResponseEntity<Map<String, Object>> handleTransicionInvalidaPedido(
            com.example.DA2Back.pedidos.excepcion.TransicionInvalidaPedidoException ex) {

        return buildError(HttpStatus.CONFLICT, ex.getMessage());
    }

    /**
     * PagoRechazadoException → 422 Unprocessable Entity
     * La pasarela de pagos (simulada) rechazo la operacion; el pago sigue pendiente.
     */
    @ExceptionHandler(com.example.DA2Back.pago.excepcion.PagoRechazadoException.class)
    public ResponseEntity<Map<String, Object>> handlePagoRechazado(
            com.example.DA2Back.pago.excepcion.PagoRechazadoException ex) {

        return buildError(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
    }

    /**
     * IllegalStateException → 409 Conflict
     * Ejemplo: intentar cancelar un pedido ya entregado.
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalState(
            IllegalStateException ex) {

        return buildError(HttpStatus.CONFLICT, ex.getMessage());
    }

    /**
     * NoSuchElementException → 404 Not Found
     * Ejemplo: pedido o comercio inexistente.
     */
    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(
            NoSuchElementException ex) {

        return buildError(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /**
     * AccessDeniedException → 403 Forbidden
     * Ejemplo: un repartidor intenta operar un pedido asignado a otro repartidor.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(
            AccessDeniedException ex) {
        return buildError(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    /**
     * DataIntegrityViolationException → 500 Internal Server Error.
     * Evita que errores de persistencia no manejados terminen delegando en /error
     * y se oculten como 403 por la configuración de seguridad.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleDataIntegrity(
            DataIntegrityViolationException ex) {

        // Los detalles del driver pueden contener parametros sensibles (incluidos hashes).
        log.warn("Error de integridad al persistir datos; detalles omitidos");

        return buildError(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "No se pudo guardar el registro por una inconsistencia de integridad en la base de datos"
        );
    }


    // -------------------------------------------------------------------------
    /*
     * Excepciones de Seguridad
     */

    @ExceptionHandler(RecursoNoEncontradoException.class)
    public ResponseEntity<Map<String, Object>> handleNoEncontrado(RecursoNoEncontradoException ex) {
        return buildError(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /** Recursos no encontrados de los módulos comercio y deposito → 404. */
    @ExceptionHandler({
            com.example.DA2Back.comercio.excepcion.RecursoNoEncontradoException.class,
            com.example.DA2Back.deposito.excepcion.RecursoNoEncontradoException.class
    })
    public ResponseEntity<Map<String, Object>> handleNoEncontradoComercioDeposito(RuntimeException ex) {
        return buildError(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(com.example.DA2Back.deposito.excepcion.AsociacionInvalidaException.class)
    public ResponseEntity<Map<String, Object>> handleAsociacionInvalida(RuntimeException ex) {
        return buildError(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(UsuarioYaExisteException.class)
    public ResponseEntity<Map<String, Object>> handleYaExiste(UsuarioYaExisteException ex) {
        return buildError(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(UsuarioBloqueadoException.class)
    public ResponseEntity<Map<String, Object>> handleBloqueado(UsuarioBloqueadoException ex) {
        return buildError(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(TransicionInvalidaException.class)
    public ResponseEntity<Map<String, Object>> handleTransicionInvalida(TransicionInvalidaException ex) {
        return buildError(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler({CredencialesInvalidasException.class,
            com.example.DA2Back.Seguridad.excepcion.RefreshTokenInvalidoException.class})
    public ResponseEntity<Map<String, Object>> handleCredencialesInvalidas(RuntimeException ex) {
        return buildError(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    @ExceptionHandler(com.example.DA2Back.transportista.excepcion.TransportistaNoDisponibleException.class)
    public ResponseEntity<Map<String, Object>> handleTransportistaNoDisponible(RuntimeException ex) {
        log.warn("Transportista externo no disponible: {}", ex.getMessage());
        return buildError(HttpStatus.SERVICE_UNAVAILABLE,
                "El transportista externo no responde. El pedido no fue creado: reintentá en unos minutos o elegí envío LogiRed.");
    }

    @ExceptionHandler(com.example.DA2Back.transportista.excepcion.TransportistaRechazoException.class)
    public ResponseEntity<Map<String, Object>> handleTransportistaRechazo(RuntimeException ex) {
        return buildError(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
    }

    /**
     * B3 / SEC-W01: Límite de intentos fallidos alcanzado → 429 Too Many Requests + Retry-After.
     */
    @ExceptionHandler(DemasiadosIntentosException.class)
    public ResponseEntity<Map<String, Object>> handleDemasiadosIntentos(DemasiadosIntentosException ex) {
        ResponseEntity<Map<String, Object>> base = problema(HttpStatus.TOO_MANY_REQUESTS,
                ex.getMessage() != null ? ex.getMessage() : "Demasiados intentos",
                ProblemDetails.TYPE_BLANK,
                Map.of("retryAfterSeconds", ex.getRetryAfterSeconds()));
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(base.getBody());
    }

    // -------------------------------------------------------------------------
    /*
     * Eje C: semantica HTTP de concurrencia e idempotencia
     */

    /** If-Match desactualizado: el pedido cambio desde que el cliente lo leyo → 412 Precondition Failed. */
    @ExceptionHandler(PrecondicionFallidaException.class)
    public ResponseEntity<Map<String, Object>> handlePrecondicionFallida(PrecondicionFallidaException ex) {
        return problema(HttpStatus.PRECONDITION_FAILED, ex.getMessage(),
                ProblemDetails.TYPE_PRECONDICION_FALLIDA, null);
    }

    /** Idempotency-Key reutilizada con un cuerpo distinto → 422 Unprocessable Content. */
    @ExceptionHandler(ClaveIdempotenciaReutilizadaException.class)
    public ResponseEntity<Map<String, Object>> handleClaveIdempotenciaReutilizada(
            ClaveIdempotenciaReutilizadaException ex) {
        return problema(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage(),
                ProblemDetails.TYPE_IDEMPOTENCY_KEY_REUTILIZADA, null);
    }

    /**
     * Deadlock, timeout de lock o version optimista vencida: la operacion no se aplico y se puede
     * reintentar tal cual → 409 Conflict (no 500: no es un error del servidor).
     */
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<Map<String, Object>> handleConcurrencia(ConcurrencyFailureException ex) {
        log.warn("Conflicto de concurrencia: {}", ex.getClass().getSimpleName());
        return problema(HttpStatus.CONFLICT,
                "La operación entró en conflicto con otra en curso; reintentá en unos instantes",
                ProblemDetails.TYPE_CONFLICTO_CONCURRENCIA, null);
    }

    /** Autenticacion fallida dentro de un controlador → 401 (mismo texto que el filtro JWT). */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Map<String, Object>> handleAutenticacion(AuthenticationException ex) {
        return buildError(HttpStatus.UNAUTHORIZED, "Se requiere autenticación");
    }

    /**
     * Red de seguridad: cualquier excepcion que ningun handler anterior haya tomado.
     *  - Las que ya traen su codigo HTTP (metodo no soportado 405, media type 415, ruta inexistente 404,
     *    ResponseStatusException, etc., todas ErrorResponse) conservan ese codigo y sus cabeceras (Allow...).
     *  - El resto es un 500 con mensaje generico: el detalle (clases, SQL, stack trace) va solo al log.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleInesperada(Exception ex) {
        if (ex instanceof ErrorResponse errorResponse) {
            ResponseEntity<Map<String, Object>> base = problema(errorResponse.getStatusCode(),
                    errorResponse.getBody().getDetail(), ProblemDetails.TYPE_BLANK, null);
            return ResponseEntity.status(base.getStatusCode())
                    .headers(errorResponse.getHeaders())
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(base.getBody());
        }
        log.error("Error no controlado", ex);
        return buildError(HttpStatus.INTERNAL_SERVER_ERROR,
                "Ocurrió un error interno. Reintentá más tarde.");
    }

    // -------------------------------------------------------------------------

    private ResponseEntity<Map<String, Object>> buildError(
            HttpStatus status, String message) {

        return problema(status, message, ProblemDetails.TYPE_BLANK, null);
    }

    /** Arma la respuesta application/problem+json (RFC 9457) con las extensiones indicadas. */
    private ResponseEntity<Map<String, Object>> problema(
            HttpStatusCode status, String detalle, String type, Map<String, Object> extensiones) {

        HttpStatus conocido = HttpStatus.resolve(status.value());
        String titulo = conocido != null ? conocido.getReasonPhrase() : "Error";
        Map<String, Object> cuerpo = ProblemDetails.cuerpo(status.value(), titulo, detalle, type);
        if (extensiones != null) {
            cuerpo.putAll(extensiones);
        }
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(cuerpo);
    }

}
