package com.example.DA2Back.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 403 generado por las reglas de URL de SecurityConfig (rol insuficiente) con cuerpo
 * application/problem+json. Sin esto Spring Security respondia 403 con el cuerpo vacio.
 */
public class ProblemaAccessDeniedHandler implements AccessDeniedHandler {

    static final String MSJ_DENEGADO = "No tenés permisos para realizar esta operación";

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(ProblemDetails.aJson(ProblemDetails.cuerpo(
                HttpStatus.FORBIDDEN.value(), HttpStatus.FORBIDDEN.getReasonPhrase(),
                MSJ_DENEGADO, ProblemDetails.TYPE_BLANK, request.getRequestURI())));
    }
}
