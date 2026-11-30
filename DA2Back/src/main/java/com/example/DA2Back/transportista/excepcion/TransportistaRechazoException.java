package com.example.DA2Back.transportista.excepcion;

/** Fault de negocio del transportista (ej. CAPACIDAD_EXCEDIDA): el servicio respondio, pero rechazo el pedido. */
public class TransportistaRechazoException extends RuntimeException {

    private final String codigo;

    public TransportistaRechazoException(String codigo, String message) {
        super(message);
        this.codigo = codigo;
    }

    public String getCodigo() {
        return codigo;
    }
}
