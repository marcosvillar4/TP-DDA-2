package com.example.DA2Back.Seguridad.validacion;

import java.nio.charset.StandardCharsets;

/** Politica compartida por cambio propio y reset administrativo; no normaliza secretos. */
public final class PoliticaPasswordNueva {
    public static final String MENSAJE = "La contraseña nueva debe tener al menos 8 caracteres y no superar 72 bytes UTF-8";

    private PoliticaPasswordNueva() { }

    public static boolean esValida(String valor) {
        return valor != null && !valor.isBlank() && valor.length() >= 8
                && valor.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    public static void validar(String valor) {
        if (!esValida(valor)) throw new IllegalArgumentException(MENSAJE);
    }
}
