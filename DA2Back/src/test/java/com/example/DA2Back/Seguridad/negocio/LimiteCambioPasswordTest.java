package com.example.DA2Back.Seguridad.negocio;

import com.example.DA2Back.Seguridad.excepcion.DemasiadosIntentosException;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class LimiteCambioPasswordTest {
    @Test void ventanaExpiraSinBloquearCuentaYEsIndependientePorUsuario() {
        AtomicLong tiempo = new AtomicLong(0);
        Clock reloj = new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { return this; }
            public Instant instant() { return Instant.ofEpochMilli(tiempo.get()); }
        };
        var limite = new LimiteCambioPassword(reloj);
        for(int i=0;i<5;i++) limite.registrar(1L);
        assertThrows(DemasiadosIntentosException.class, () -> limite.registrar(1L));
        assertDoesNotThrow(() -> limite.registrar(2L));
        tiempo.set(900000);
        assertDoesNotThrow(() -> limite.registrar(1L));
    }
}
