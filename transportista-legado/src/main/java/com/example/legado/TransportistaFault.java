package com.example.legado;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;
import jakarta.xml.ws.WebFault;

/** Fault de negocio del contrato: viaja en el SOAP Fault como detail {codigo, mensaje}. */
@WebFault(name = "TransportistaFault", targetNamespace = TransportistaLegadoService.NS,
        faultBean = "com.example.legado.TransportistaFault$Info")
public class TransportistaFault extends Exception {

    private final Info faultInfo;

    public TransportistaFault(String codigo, String mensaje) {
        super(mensaje);
        this.faultInfo = new Info(codigo, mensaje);
    }

    public TransportistaFault(String mensaje, Info faultInfo) {
        super(mensaje);
        this.faultInfo = faultInfo;
    }

    public Info getFaultInfo() { return faultInfo; }

    @XmlAccessorType(XmlAccessType.FIELD)
    @XmlType(name = "TransportistaFault", namespace = TransportistaLegadoService.NS,
            propOrder = {"codigo", "mensaje"})
    public static class Info {
        private String codigo;
        private String mensaje;

        public Info() { }
        public Info(String codigo, String mensaje) { this.codigo = codigo; this.mensaje = mensaje; }
        public String getCodigo() { return codigo; }
        public void setCodigo(String codigo) { this.codigo = codigo; }
        public String getMensaje() { return mensaje; }
        public void setMensaje(String mensaje) { this.mensaje = mensaje; }
    }
}
