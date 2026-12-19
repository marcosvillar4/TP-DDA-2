package com.example.DA2Back.Seguridad.excepcion;

/** 400 de negocio: no es un 401 y no debe disparar refresh automatico. */
public class CambioPasswordInvalidoException extends RuntimeException {
    private final String codigo;

    public CambioPasswordInvalidoException(String codigo, String mensaje) {
        super(mensaje);
        this.codigo = codigo;
    }

    public String getCodigo() { return codigo; }

    /** Enlace o código de recuperación desconocido, vencido o ya usado: mismo mensaje para los tres casos. */
    public static CambioPasswordInvalidoException enlaceInvalido() {
        return new CambioPasswordInvalidoException("ENLACE_RESET_INVALIDO",
                "El enlace o el código es inválido o venció. Solicitá uno nuevo.");
    }
}
