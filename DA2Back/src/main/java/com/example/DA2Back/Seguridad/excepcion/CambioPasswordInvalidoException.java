package com.example.DA2Back.Seguridad.excepcion;

/** 400 de negocio: no es un 401 y no debe disparar refresh automatico. */
public class CambioPasswordInvalidoException extends RuntimeException {
    private final String codigo;

    public CambioPasswordInvalidoException(String codigo, String mensaje) {
        super(mensaje);
        this.codigo = codigo;
    }

    public String getCodigo() { return codigo; }
}
