package com.example.DA2Back.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProblemaAccessDeniedHandlerTest {

    @Test
    @DisplayName("403 por rol insuficiente: application/problem+json con la instancia del request")
    void responde403ProblemJson() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        new ProblemaAccessDeniedHandler().handle(
                new MockHttpServletRequest("DELETE", "/api/pedidos/3/cancelar"), response,
                new AccessDeniedException("x"));

        assertEquals(403, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/problem+json"));
        String body = response.getContentAsString();
        assertTrue(body.contains("\"status\":403"), body);
        assertTrue(body.contains("\"title\":\"Forbidden\""), body);
        assertTrue(body.contains("\"instance\":\"/api/pedidos/3/cancelar\""), body);
        assertTrue(body.contains("\"message\":"), body);
    }
}
