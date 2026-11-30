package com.example.DA2Back.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.example.DA2Back.transportista.excepcion.TransportistaNoDisponibleException;
import com.example.DA2Back.transportista.excepcion.TransportistaRechazoException;

class GlobalExceptionHandlerTransportistaTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("Transportista no disponible -> 503 con mensaje de usuario, sin detalle tecnico")
    void noDisponible503() {
        ResponseEntity<Map<String, Object>> r = handler.handleTransportistaNoDisponible(
                new TransportistaNoDisponibleException("Connection refused: transportista-legado:8090"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, r.getStatusCode());
        assertNotNull(r.getBody());
        String mensaje = String.valueOf(r.getBody().get("message"));
        assertEquals(503, r.getBody().get("status"));
        assertFalse(mensaje.contains("Connection refused"));
        assertFalse(mensaje.contains("8090"));
    }

    @Test
    @DisplayName("Rechazo de negocio del transportista -> 422 con el mensaje del Fault")
    void rechazo422() {
        ResponseEntity<Map<String, Object>> r = handler.handleTransportistaRechazo(
                new TransportistaRechazoException("CAPACIDAD_EXCEDIDA", "Maximo 50 objetos"));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, r.getStatusCode());
        assertNotNull(r.getBody());
        assertEquals("Maximo 50 objetos", r.getBody().get("message"));
    }
}
