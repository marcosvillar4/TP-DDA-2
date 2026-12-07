package com.example.DA2Back.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProblemDetailsTest {

    @Test
    @DisplayName("RFC 9457: type, title, status, detail e instance, mas las extensiones de compatibilidad")
    void miembrosEstandarYCompatibilidad() {
        Map<String, Object> c = ProblemDetails.cuerpo(409, "Conflict", "Estado invalido",
                ProblemDetails.TYPE_BLANK, "/api/pedidos/5");

        assertEquals("about:blank", c.get("type"));
        assertEquals("Conflict", c.get("title"));
        assertEquals(409, c.get("status"));
        assertEquals("Estado invalido", c.get("detail"));
        assertEquals("/api/pedidos/5", c.get("instance"));
        // formato anterior de la API (el frontend lee "message")
        assertEquals("Estado invalido", c.get("message"));
        assertEquals("Conflict", c.get("error"));
        assertNotNull(c.get("timestamp"));
    }

    @Test
    @DisplayName("Sin detalle: texto por defecto; sin instancia: el miembro se omite; type nulo -> about:blank")
    void valoresPorDefecto() {
        Map<String, Object> c = ProblemDetails.cuerpo(500, "Internal Server Error", null, null, null);

        assertEquals("Sin detalle", c.get("detail"));
        assertEquals("about:blank", c.get("type"));
        assertFalse(c.containsKey("instance"));
    }

    @Test
    @DisplayName("La instancia se toma del request en curso, sin query string")
    void instanciaDelRequestActual() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/pedidos/9");
        request.setQueryString("token=secreto");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            Map<String, Object> c = ProblemDetails.cuerpo(404, "Not Found", "x", null);
            assertEquals("/api/pedidos/9", c.get("instance"));
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
        assertNull(ProblemDetails.instanciaActual());
    }

    @Test
    @DisplayName("aJson: numeros sin comillas y texto escapado")
    void serializacionJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", 401);
        m.put("ok", true);
        m.put("detail", "dijo \"hola\"\\\n\t\r y \u0001");

        assertEquals("{\"status\":401,\"ok\":true,\"detail\":\"dijo \\\"hola\\\"\\\\\\n\\t\\r y \\u0001\"}",
                ProblemDetails.aJson(m));
    }
}
