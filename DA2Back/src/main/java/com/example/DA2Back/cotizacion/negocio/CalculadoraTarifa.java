package com.example.DA2Back.cotizacion.negocio;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.example.DA2Back.pedidos.dato.TipoEnvio;

/**
 * Regla de precio (configurable en application.properties):
 *
 *   LOGIRED (repartidor propio): max( tarifaMinima, base + km * precioPorKm + objetos * precioPorObjeto )
 *   EXTERNO (transportista):     la misma formula x recargoTransportista (por defecto 1,5: 50 % mas caro)
 *
 * El recargo se aplica a cada componente (base, distancia, objetos y minima), asi el desglose siempre suma el total.
 */
@Component
public class CalculadoraTarifa {

    /** Desglose del calculo. */
    public record Desglose(BigDecimal base, BigDecimal porDistancia, BigDecimal porObjetos,
                           BigDecimal total, boolean minimaAplicada, String moneda) { }

    private final BigDecimal tarifaBase;
    private final BigDecimal precioPorKm;
    private final BigDecimal precioPorObjeto;
    private final BigDecimal tarifaMinima;
    private final String moneda;
    private final BigDecimal recargoTransportista;

    @Autowired
    public CalculadoraTarifa(
            @Value("${app.cotizacion.tarifa-base:1500}") BigDecimal tarifaBase,
            @Value("${app.cotizacion.precio-por-km:450}") BigDecimal precioPorKm,
            @Value("${app.cotizacion.precio-por-objeto:120}") BigDecimal precioPorObjeto,
            @Value("${app.cotizacion.tarifa-minima:2000}") BigDecimal tarifaMinima,
            @Value("${app.cotizacion.moneda:ARS}") String moneda,
            @Value("${app.cotizacion.recargo-transportista:1.5}") BigDecimal recargoTransportista) {
        if (recargoTransportista == null || recargoTransportista.compareTo(BigDecimal.ONE) < 0) {
            throw new IllegalArgumentException("El recargo del transportista debe ser >= 1");
        }
        this.tarifaBase = tarifaBase;
        this.precioPorKm = precioPorKm;
        this.precioPorObjeto = precioPorObjeto;
        this.tarifaMinima = tarifaMinima;
        this.moneda = moneda;
        this.recargoTransportista = recargoTransportista;
    }

    /** Compatibilidad: sin recargo propio se usa el valor por defecto (1,5). */
    public CalculadoraTarifa(BigDecimal tarifaBase, BigDecimal precioPorKm, BigDecimal precioPorObjeto,
                             BigDecimal tarifaMinima, String moneda) {
        this(tarifaBase, precioPorKm, precioPorObjeto, tarifaMinima, moneda, new BigDecimal("1.5"));
    }

    /** Tarifa del repartidor propio (LOGIRED). */
    public Desglose calcular(double distanciaKm, int cantidadObjetos) {
        return calcular(distanciaKm, cantidadObjetos, TipoEnvio.LOGIRED);
    }

    public Desglose calcular(double distanciaKm, int cantidadObjetos, TipoEnvio tipoEnvio) {
        if (Double.isNaN(distanciaKm) || distanciaKm < 0) {
            throw new IllegalArgumentException("La distancia no puede ser negativa");
        }
        if (cantidadObjetos < 0) {
            throw new IllegalArgumentException("La cantidad de objetos no puede ser negativa");
        }
        BigDecimal f = tipoEnvio == TipoEnvio.EXTERNO ? recargoTransportista : BigDecimal.ONE;
        BigDecimal base = dinero(tarifaBase.multiply(f));
        BigDecimal porDistancia = dinero(BigDecimal.valueOf(distanciaKm).multiply(precioPorKm).multiply(f));
        BigDecimal porObjetos = dinero(BigDecimal.valueOf(cantidadObjetos).multiply(precioPorObjeto).multiply(f));
        BigDecimal minima = dinero(tarifaMinima.multiply(f));
        BigDecimal subtotal = base.add(porDistancia).add(porObjetos);
        boolean aplicaMinima = subtotal.compareTo(minima) < 0;
        BigDecimal total = aplicaMinima ? minima : subtotal;
        return new Desglose(base, porDistancia, porObjetos, total, aplicaMinima, moneda);
    }

    private static BigDecimal dinero(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
