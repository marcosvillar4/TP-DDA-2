package com.example.DA2Back.pedidos.excepcion;

/**
 * Se lanza cuando la precondicion HTTP del cliente (cabecera If-Match) no coincide con el
 * ETag actual del recurso: alguien lo modifico despues de que el cliente lo leyo.
 * El GlobalExceptionHandler la traduce a 412 Precondition Failed.
 */
public class PrecondicionFallidaException extends RuntimeException {
    public PrecondicionFallidaException(String message) {
        super(message);
    }
}
