package com.example.DA2Back.cotizacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.DA2Back.cotizacion.negocio.CalculadoraTarifa;
import com.example.DA2Back.pedidos.dato.TipoEnvio;

class CalculadoraTarifaTransportistaTest {

    // base 1500 + 450/km + 120/objeto, minimo 2000, recargo transportista x1,5
    private final CalculadoraTarifa tarifa = new CalculadoraTarifa(
            new BigDecimal("1500"), new BigDecimal("450"), new BigDecimal("120"),
            new BigDecimal("2000"), "ARS", new BigDecimal("1.5"));

    @Test
    @DisplayName("LOGIRED no cambia: 4110.00 para 5 km y 3 objetos")
    void logiRedSinCambios() {
        assertEquals(new BigDecimal("4110.00"), tarifa.calcular(5.0, 3, TipoEnvio.LOGIRED).total());
        assertEquals(new BigDecimal("4110.00"), tarifa.calcular(5.0, 3).total());
    }

    @Test
    @DisplayName("EXTERNO cuesta 1,5 veces y el desglose suma el total")
    void externoMasCaroYDesgloseConsistente() {
        var d = tarifa.calcular(5.0, 3, TipoEnvio.EXTERNO);

        assertEquals(new BigDecimal("2250.00"), d.base());
        assertEquals(new BigDecimal("3375.00"), d.porDistancia());
        assertEquals(new BigDecimal("540.00"), d.porObjetos());
        assertEquals(new BigDecimal("6165.00"), d.total());
        assertEquals(d.total(), d.base().add(d.porDistancia()).add(d.porObjetos()));
    }

    @Test
    @DisplayName("La tarifa minima tambien lleva recargo (2000 -> 3000)")
    void minimaConRecargo() {
        var d = tarifa.calcular(0.0, 0, TipoEnvio.EXTERNO); // 2250 < 3000

        assertEquals(new BigDecimal("3000.00"), d.total());
        assertTrue(d.minimaAplicada());
    }

    @Test
    @DisplayName("Para cualquier distancia y cantidad, EXTERNO > LOGIRED")
    void externoSiempreMasCaro() {
        for (double km : new double[] {0, 0.5, 3, 12, 40}) {
            for (int n : new int[] {0, 1, 5, 30}) {
                assertTrue(tarifa.calcular(km, n, TipoEnvio.EXTERNO).total()
                        .compareTo(tarifa.calcular(km, n, TipoEnvio.LOGIRED).total()) > 0, km + " km, " + n);
            }
        }
    }

    @Test
    @DisplayName("tipoEnvio null se trata como LOGIRED")
    void nullEsLogiRed() {
        assertEquals(tarifa.calcular(5.0, 3).total(), tarifa.calcular(5.0, 3, null).total());
    }

    @Test
    @DisplayName("Un recargo menor a 1 (transportista mas barato) se rechaza al configurar")
    void recargoInvalido() {
        assertThrows(IllegalArgumentException.class, () -> new CalculadoraTarifa(
                new BigDecimal("1500"), new BigDecimal("450"), new BigDecimal("120"),
                new BigDecimal("2000"), "ARS", new BigDecimal("0.9")));
    }

    @Test
    @DisplayName("Valida distancia y cantidad negativas tambien para EXTERNO")
    void validaciones() {
        assertThrows(IllegalArgumentException.class, () -> tarifa.calcular(-1, 1, TipoEnvio.EXTERNO));
        assertThrows(IllegalArgumentException.class, () -> tarifa.calcular(1, -1, TipoEnvio.EXTERNO));
    }
}
