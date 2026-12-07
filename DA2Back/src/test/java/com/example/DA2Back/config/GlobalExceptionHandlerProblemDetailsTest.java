package com.example.DA2Back.config;

import com.example.DA2Back.Seguridad.excepcion.CambioPasswordInvalidoException;
import com.example.DA2Back.idempotencia.excepcion.ClaveIdempotenciaReutilizadaException;
import com.example.DA2Back.pedidos.excepcion.PrecondicionFallidaException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Eje C: errores en formato Problem Details (RFC 9457) y codigos de estado de concurrencia/idempotencia. */
class GlobalExceptionHandlerProblemDetailsTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static void assertProblem(ResponseEntity<Map<String, Object>> r, HttpStatus status) {
        assertEquals(status, r.getStatusCode());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, r.getHeaders().getContentType());
        Map<String, Object> b = r.getBody();
        assertNotNull(b);
        assertEquals(status.value(), b.get("status"));
        // Spring 7 nombra al 422 "Unprocessable Content" (RFC 9110); resolve() devuelve ese nombre vigente.
        assertEquals(HttpStatus.resolve(status.value()).getReasonPhrase(), b.get("title"));
        assertNotNull(b.get("type"));
        assertEquals(b.get("detail"), b.get("message"), "detail y message llevan el mismo texto");
    }

    @Test
    @DisplayName("If-Match desactualizado -> 412 con type propio")
    void precondicionFallida412() {
        ResponseEntity<Map<String, Object>> r =
                handler.handlePrecondicionFallida(new PrecondicionFallidaException("cambio"));

        assertProblem(r, HttpStatus.PRECONDITION_FAILED);
        assertEquals(ProblemDetails.TYPE_PRECONDICION_FALLIDA, r.getBody().get("type"));
        assertEquals("cambio", r.getBody().get("detail"));
    }

    @Test
    @DisplayName("Idempotency-Key reutilizada con otro cuerpo -> 422 con type propio")
    void claveReutilizada422() {
        ResponseEntity<Map<String, Object>> r = handler.handleClaveIdempotenciaReutilizada(
                new ClaveIdempotenciaReutilizadaException("otra solicitud"));

        assertProblem(r, HttpStatus.UNPROCESSABLE_ENTITY);
        assertEquals(ProblemDetails.TYPE_IDEMPOTENCY_KEY_REUTILIZADA, r.getBody().get("type"));
    }

    @Test
    @DisplayName("Deadlock / timeout de lock -> 409 reintentable, sin filtrar el mensaje del driver")
    void concurrencia409() {
        ResponseEntity<Map<String, Object>> r =
                handler.handleConcurrencia(new CannotAcquireLockException("Deadlock found; SQL [insert ...]"));

        assertProblem(r, HttpStatus.CONFLICT);
        assertEquals(ProblemDetails.TYPE_CONFLICTO_CONCURRENCIA, r.getBody().get("type"));
        assertFalse(String.valueOf(r.getBody().get("detail")).contains("SQL"));
    }

    @Test
    @DisplayName("Excepcion inesperada -> 500 generico: ni clases ni SQL hacia el cliente")
    void inesperada500() {
        ResponseEntity<Map<String, Object>> r =
                handler.handleInesperada(new RuntimeException("jdbc:mysql://host/db password=abc"));

        assertProblem(r, HttpStatus.INTERNAL_SERVER_ERROR);
        String detalle = String.valueOf(r.getBody().get("detail"));
        assertFalse(detalle.contains("jdbc") || detalle.contains("password"), detalle);
    }

    @Test
    @DisplayName("Excepciones de Spring MVC (405) conservan su codigo y la cabecera Allow")
    void metodoNoSoportado405() {
        ResponseEntity<Map<String, Object>> r = handler.handleInesperada(
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET", "POST")));

        assertProblem(r, HttpStatus.METHOD_NOT_ALLOWED);
        assertTrue(r.getHeaders().getAllow().contains(HttpMethod.GET));
    }

    @Test
    @DisplayName("ResponseStatusException conserva su codigo y su motivo")
    void responseStatusException() {
        ResponseEntity<Map<String, Object>> r = handler.handleInesperada(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe"));

        assertProblem(r, HttpStatus.NOT_FOUND);
        assertEquals("no existe", r.getBody().get("detail"));
    }

    @Test
    @DisplayName("AuthenticationException dentro de un controlador -> 401")
    void autenticacion401() {
        assertProblem(handler.handleAutenticacion(new BadCredentialsException("x")), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Todos los errores existentes pasan a application/problem+json y conservan extensiones propias")
    void erroresExistentesEnProblemJson() {
        ResponseEntity<Map<String, Object>> badRequest = handler.handleIllegalArgument(new IllegalArgumentException("dato"));
        assertProblem(badRequest, HttpStatus.BAD_REQUEST);

        ResponseEntity<Map<String, Object>> password =
                handler.handleCambioPassword(new CambioPasswordInvalidoException("PASSWORD_DEBIL", "debil"));
        assertProblem(password, HttpStatus.BAD_REQUEST);
        assertEquals("PASSWORD_DEBIL", password.getBody().get("code"));
    }
}
