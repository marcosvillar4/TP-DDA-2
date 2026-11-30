package com.example.legado;

import java.math.BigDecimal;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "CotizacionEnvio", namespace = TransportistaLegadoService.NS,
        propOrder = {"tarifa", "moneda", "plazoHoras"})
public class CotizacionEnvio {
    private BigDecimal tarifa;
    private String moneda;
    private int plazoHoras;

    public BigDecimal getTarifa() { return tarifa; }
    public void setTarifa(BigDecimal tarifa) { this.tarifa = tarifa; }
    public String getMoneda() { return moneda; }
    public void setMoneda(String moneda) { this.moneda = moneda; }
    public int getPlazoHoras() { return plazoHoras; }
    public void setPlazoHoras(int plazoHoras) { this.plazoHoras = plazoHoras; }
}
