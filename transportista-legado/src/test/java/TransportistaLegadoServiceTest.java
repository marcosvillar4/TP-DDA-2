package com.example.legado;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TransportistaLegadoServiceTest {

    private TransportistaLegadoService service;

    @BeforeEach
    void setUp() {
        service = new TransportistaLegadoService();
    }

    private String codigoFault(Executable e) {
        return assertThrows(TransportistaFault.class, e::run).getFaultInfo().getCodigo();
    }

    @FunctionalInterface
    private interface Executable { void run() throws Exception; }

    @Test
    @DisplayName("cotizarEnvio: tarifa = 1800 + 150 por objeto, ARS, 48 h")
    void cotizacion() throws Exception {
        CotizacionEnvio c = service.cotizarEnvio("Dep 1", "Calle 123", 3);

        assertEquals(new BigDecimal("2250.00"), c.getTarifa());
        assertEquals("ARS", c.getMoneda());
        assertEquals(48, c.getPlazoHoras());
    }

    @Test
    @DisplayName("Borde: exactamente 50 objetos es valido; 51 excede la capacidad")
    void bordeCapacidad() throws Exception {
        assertEquals(new BigDecimal("9300.00"), service.cotizarEnvio("A", "B", 50).getTarifa());
        assertEquals("CAPACIDAD_EXCEDIDA", codigoFault(() -> service.cotizarEnvio("A", "B", 51)));
    }

    @Test
    @DisplayName("Valida direcciones y cantidad con codigos de Fault de negocio")
    void validaciones() {
        assertEquals("DIRECCION_INVALIDA", codigoFault(() -> service.cotizarEnvio(null, "B", 1)));
        assertEquals("DIRECCION_INVALIDA", codigoFault(() -> service.cotizarEnvio("A", "  ", 1)));
        assertEquals("CANTIDAD_INVALIDA", codigoFault(() -> service.cotizarEnvio("A", "B", 0)));
        assertEquals("CANTIDAD_INVALIDA", codigoFault(() -> service.cotizarEnvio("A", "B", -2)));
    }

    @Test
    @DisplayName("altaEnvio: devuelve codigos con prefijo ENV-/TRK- y estado REGISTRADO")
    void alta() throws Exception {
        EnvioLegado e = service.altaEnvio("PED-1", "Dep 1", "Calle 123", 2);

        assertTrue(e.getCodigoEnvio().startsWith("ENV-"));
        assertTrue(e.getCodigoSeguimiento().startsWith("TRK-"));
        assertEquals("REGISTRADO", e.getEstado());
        assertEquals(new BigDecimal("2100.00"), e.getTarifa());
    }

    @Test
    @DisplayName("altaEnvio es idempotente por referencia: reintentar devuelve el mismo envio")
    void altaIdempotente() throws Exception {
        EnvioLegado a = service.altaEnvio("PED-1", "Dep 1", "Calle 123", 2);
        EnvioLegado b = service.altaEnvio(" PED-1 ", "Dep 1", "Calle 123", 2);
        EnvioLegado otro = service.altaEnvio("PED-2", "Dep 1", "Calle 123", 2);

        assertEquals(a.getCodigoEnvio(), b.getCodigoEnvio());
        assertNotEquals(a.getCodigoEnvio(), otro.getCodigoEnvio());
    }

    @Test
    @DisplayName("altaEnvio: referencia vacia -> REFERENCIA_INVALIDA")
    void referenciaObligatoria() {
        assertEquals("REFERENCIA_INVALIDA", codigoFault(() -> service.altaEnvio(" ", "A", "B", 1)));
        assertEquals("REFERENCIA_INVALIDA", codigoFault(() -> service.altaEnvio(null, "A", "B", 1)));
    }

    @Test
    @DisplayName("consultarEnvio: devuelve el envio creado; uno inexistente -> ENVIO_INEXISTENTE")
    void consulta() throws Exception {
        EnvioLegado creado = service.altaEnvio("PED-1", "A", "B", 1);

        assertEquals(creado.getCodigoSeguimiento(), service.consultarEnvio(creado.getCodigoEnvio()).getCodigoSeguimiento());
        assertEquals("ENVIO_INEXISTENTE", codigoFault(() -> service.consultarEnvio("ENV-NOPE")));
        assertEquals("ENVIO_INEXISTENTE", codigoFault(() -> service.consultarEnvio(null)));
    }

    @Test
    @DisplayName("Gancho [ERROR]: falla tecnica (no es un Fault de negocio)")
    void falloTecnicoSimulado() {
        assertThrows(IllegalStateException.class, () -> service.altaEnvio("PED-9", "A", "Calle [ERROR]", 1));
        assertThrows(IllegalStateException.class, () -> service.cotizarEnvio("A", "Calle [ERROR]", 1));
    }

    @Test
    @DisplayName("Un alta fallida no deja envio registrado")
    void altaFallidaNoPersiste() throws Exception {
        assertThrows(TransportistaFault.class, () -> service.altaEnvio("PED-5", "A", "B", 99));
        EnvioLegado nuevo = service.altaEnvio("PED-5", "A", "B", 1);
        assertTrue(nuevo.getCodigoEnvio().startsWith("ENV-"));
    }
}
