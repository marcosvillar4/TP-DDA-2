package com.example.DA2Back.idempotencia;

import com.example.DA2Back.idempotencia.dato.RegistroIdempotencia;
import com.example.DA2Back.idempotencia.dato.RegistroIdempotenciaRepository;
import com.example.DA2Back.idempotencia.excepcion.ClaveIdempotenciaReutilizadaException;
import com.example.DA2Back.idempotencia.negocio.ServicioIdempotencia;
import com.example.DA2Back.idempotencia.negocio.ServicioIdempotencia.Resultado;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ServicioIdempotenciaTest {

    private static final Long USUARIO = 1L;
    private static final String CLAVE = "clave-123";
    private static final String HUELLA = "huella-A";

    @Mock private RegistroIdempotenciaRepository registros;
    @Mock private EntityManager entityManager;
    @Mock private PlatformTransactionManager transacciones;

    private ServicioIdempotencia servicio;

    @BeforeEach
    void preparar() {
        lenient().when(transacciones.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        servicio = new ServicioIdempotencia(registros, entityManager, transacciones, 24);
    }

    private static RegistroIdempotencia existente(String huella, String referencia) {
        RegistroIdempotencia registro = new RegistroIdempotencia(USUARIO, CLAVE, huella);
        registro.setReferencia(referencia);
        return registro;
    }

    @Test
    @DisplayName("Primera ejecucion: corre la operacion, guarda la referencia y confirma la transaccion")
    void primeraEjecucion() {
        when(registros.saveAndFlush(any(RegistroIdempotencia.class))).thenAnswer(i -> i.getArgument(0));

        Resultado<String> r = servicio.ejecutar(CLAVE, USUARIO, HUELLA, () -> "pedido", valor -> "42");

        assertFalse(r.repetido());
        assertEquals("pedido", r.valor());
        assertEquals("42", r.referencia());
        ArgumentCaptor<RegistroIdempotencia> guardado = ArgumentCaptor.forClass(RegistroIdempotencia.class);
        verify(registros).save(guardado.capture());
        assertEquals("42", guardado.getValue().getReferencia());
        assertEquals(HUELLA, guardado.getValue().getHuella());
        assertEquals(CLAVE, guardado.getValue().getClave());
        assertEquals(USUARIO, guardado.getValue().getUsuarioId());
        verify(transacciones).commit(any());
        verify(transacciones, never()).rollback(any());
        verify(entityManager).clear();
    }

    @Test
    @DisplayName("Clave repetida con la misma solicitud: NO ejecuta la operacion y devuelve la referencia original")
    void repeticionNoVuelveAEjecutar() {
        when(registros.saveAndFlush(any(RegistroIdempotencia.class)))
                .thenThrow(new DataIntegrityViolationException("duplicado"));
        when(registros.findByUsuarioIdAndClave(USUARIO, CLAVE))
                .thenReturn(Optional.of(existente(HUELLA, "42")));
        AtomicInteger ejecuciones = new AtomicInteger();

        Resultado<String> r = servicio.ejecutar(CLAVE, USUARIO, HUELLA,
                () -> { ejecuciones.incrementAndGet(); return "nuevo"; }, valor -> "99");

        assertTrue(r.repetido());
        assertEquals("42", r.referencia());
        assertNull(r.valor());
        assertEquals(0, ejecuciones.get(), "la operacion protegida no debe volver a correr");
        verify(transacciones).rollback(any());
        verify(registros, never()).save(any());
        verify(entityManager, never()).clear();
    }

    @Test
    @DisplayName("Clave usada con otra solicitud -> ClaveIdempotenciaReutilizadaException (422)")
    void claveReutilizadaConOtroCuerpo() {
        when(registros.saveAndFlush(any(RegistroIdempotencia.class)))
                .thenThrow(new DataIntegrityViolationException("duplicado"));
        when(registros.findByUsuarioIdAndClave(USUARIO, CLAVE))
                .thenReturn(Optional.of(existente("huella-B", "42")));

        assertThrows(ClaveIdempotenciaReutilizadaException.class,
                () -> servicio.ejecutar(CLAVE, USUARIO, HUELLA, () -> "x", valor -> "1"));
    }

    @Test
    @DisplayName("Violacion de integridad que NO es de la clave (la propia operacion) se propaga tal cual")
    void violacionAjenaALaClave() {
        when(registros.saveAndFlush(any(RegistroIdempotencia.class))).thenAnswer(i -> i.getArgument(0));
        when(registros.findByUsuarioIdAndClave(USUARIO, CLAVE)).thenReturn(Optional.empty());
        DataIntegrityViolationException propia = new DataIntegrityViolationException("codigo_envio duplicado");

        DataIntegrityViolationException lanzada = assertThrows(DataIntegrityViolationException.class,
                () -> servicio.ejecutar(CLAVE, USUARIO, HUELLA, () -> { throw propia; }, valor -> "1"));

        assertSame(propia, lanzada);
    }

    @Test
    @DisplayName("Si la operacion falla se hace rollback (tambien del registro): la clave queda libre")
    void falloDeLaOperacionLiberaLaClave() {
        when(registros.saveAndFlush(any(RegistroIdempotencia.class))).thenAnswer(i -> i.getArgument(0));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> servicio.ejecutar(CLAVE, USUARIO, HUELLA,
                        () -> { throw new IllegalStateException("sin stock"); }, valor -> "1"));

        assertEquals("sin stock", ex.getMessage());
        verify(transacciones).rollback(any());
        verify(transacciones, never()).commit(any());
        verify(registros, never()).save(any());
    }

    @ParameterizedTest(name = "clave invalida [{0}]")
    @NullSource
    @ValueSource(strings = {"", " ", "con espacio", "tab\tulador", "ñandú"})
    @DisplayName("Claves vacias, con espacios o no ASCII se rechazan antes de tocar la base")
    void clavesInvalidas(String clave) {
        assertThrows(IllegalArgumentException.class,
                () -> servicio.ejecutar(clave, USUARIO, HUELLA, () -> "x", valor -> "1"));
        verifyNoInteractions(registros);
    }

    @Test
    @DisplayName("Largo de la clave: 255 caracteres se aceptan, 256 se rechazan")
    void largoDeLaClave() {
        when(registros.saveAndFlush(any(RegistroIdempotencia.class))).thenAnswer(i -> i.getArgument(0));

        assertFalse(servicio.ejecutar("k".repeat(255), USUARIO, HUELLA, () -> "x", v -> "1").repetido());
        assertThrows(IllegalArgumentException.class,
                () -> servicio.ejecutar("k".repeat(256), USUARIO, HUELLA, () -> "x", v -> "1"));
    }

    @Test
    @DisplayName("Sin usuario autenticado no hay idempotencia posible")
    void usuarioObligatorio() {
        assertThrows(IllegalArgumentException.class,
                () -> servicio.ejecutar(CLAVE, null, HUELLA, () -> "x", v -> "1"));
        verifyNoInteractions(registros);
    }

    @Test
    @DisplayName("La huella es un SHA-256 hexadecimal determinista y sensible al contenido")
    void huella() {
        String a = ServicioIdempotencia.huella("contenido");

        assertEquals(64, a.length());
        assertEquals(a, ServicioIdempotencia.huella("contenido"));
        assertNotEquals(a, ServicioIdempotencia.huella("contenido2"));
    }

    @Test
    @DisplayName("La purga borra solo claves mas viejas que el TTL (24 h)")
    void purgaPorTtl() {
        when(registros.deleteByCreadoEnBefore(any(Instant.class))).thenReturn(3L);
        Instant antes = Instant.now().minus(24, ChronoUnit.HOURS);

        servicio.purgarVencidos();

        ArgumentCaptor<Instant> limite = ArgumentCaptor.forClass(Instant.class);
        verify(registros).deleteByCreadoEnBefore(limite.capture());
        Instant despues = Instant.now().minus(24, ChronoUnit.HOURS);
        assertFalse(limite.getValue().isBefore(antes));
        assertFalse(limite.getValue().isAfter(despues));
    }

    @Test
    @DisplayName("La purga sin claves vencidas no falla")
    void purgaSinVencidos() {
        when(registros.deleteByCreadoEnBefore(any(Instant.class))).thenReturn(0L);

        assertDoesNotThrow(() -> servicio.purgarVencidos());
    }
}
