package com.example.DA2Back.Seguridad.negocio.recuperacion;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.example.DA2Back.Seguridad.dato.EstadoUsuario;
import com.example.DA2Back.Seguridad.dato.Rol;
import com.example.DA2Back.Seguridad.dato.Usuario;
import com.example.DA2Back.Seguridad.dato.UsuarioRepository;
import com.example.DA2Back.Seguridad.excepcion.CambioPasswordInvalidoException;
import com.example.DA2Back.Seguridad.excepcion.RecursoNoEncontradoException;
import com.example.DA2Back.Seguridad.negocio.IUsuarioService;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RecuperacionPasswordServiceTest {

    @Mock UsuarioRepository usuarios;
    @Mock IUsuarioService usuarioService;
    MetodoRecuperacion email;
    RecuperacionPasswordService servicio;

    @BeforeEach
    void preparar() {
        email = mock(MetodoRecuperacion.class);
        when(email.id()).thenReturn("EMAIL");
        when(email.aplicaA(any())).thenReturn(true);
        servicio = new RecuperacionPasswordService(usuarios, usuarioService, List.of(email));
    }

    private Usuario usuario(EstadoUsuario estado) {
        return Usuario.builder().id(3L).email("ana@test.invalid").nombre("Ana").apellido("G")
                .DNI("1").telefono("1").password("h").rol(Rol.COMERCIO).estado(estado).build();
    }

    private static void assertCodigo(String codigo, CambioPasswordInvalidoException ex) {
        assertEquals(codigo, ex.getCodigo());
    }

    // ------------------------------------------------------- construcción

    @Test
    @DisplayName("Los métodos disponibles se descubren por id, normalizados en mayúsculas")
    void metodosDisponibles() {
        MetodoRecuperacion sms = mock(MetodoRecuperacion.class);
        when(sms.id()).thenReturn(" sms ");
        var s = new RecuperacionPasswordService(usuarios, usuarioService, List.of(email, sms));

        assertEquals(java.util.Set.of("EMAIL", "SMS"), s.metodosDisponibles());
    }

    @Test
    @DisplayName("Dos métodos con el mismo id (sin distinguir mayúsculas) hacen fallar el arranque")
    void metodosDuplicados() {
        MetodoRecuperacion otro = mock(MetodoRecuperacion.class);
        when(otro.id()).thenReturn("email");

        assertThrows(IllegalStateException.class,
                () -> new RecuperacionPasswordService(usuarios, usuarioService, List.of(email, otro)));
    }

    @Test
    @DisplayName("El conjunto de métodos expuesto es de solo lectura")
    void metodosDisponiblesEsInmodificable() {
        assertThrows(UnsupportedOperationException.class, () -> servicio.metodosDisponibles().add("X"));
    }

    // ------------------------------------------------------------ solicitar

    @Test
    @DisplayName("solicitar con cuenta VALIDADA inicia el desafío")
    void solicitarCuentaValidada() {
        Usuario u = usuario(EstadoUsuario.VALIDADO);
        when(usuarios.findByEmail("ana@test.invalid")).thenReturn(Optional.of(u));

        servicio.solicitar("EMAIL", "ana@test.invalid");

        verify(email).iniciar(u);
    }

    @Test
    @DisplayName("solicitar ignora espacios del correo y mayúsculas/minúsculas del método")
    void solicitarNormalizaEntrada() {
        Usuario u = usuario(EstadoUsuario.VALIDADO);
        when(usuarios.findByEmail("ana@test.invalid")).thenReturn(Optional.of(u));

        servicio.solicitar("  email ", "  ana@test.invalid  ");

        verify(email).iniciar(u);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("Sin método se usa EMAIL por defecto")
    void solicitarMetodoPorDefecto(String metodoId) {
        Usuario u = usuario(EstadoUsuario.VALIDADO);
        when(usuarios.findByEmail("ana@test.invalid")).thenReturn(Optional.of(u));

        servicio.solicitar(metodoId, "ana@test.invalid");

        verify(email).iniciar(u);
        assertEquals("EMAIL", RecuperacionPasswordService.METODO_POR_DEFECTO);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "\t"})
    @DisplayName("solicitar con correo nulo o en blanco no consulta la base ni falla")
    void solicitarCorreoVacio(String correo) {
        assertDoesNotThrow(() -> servicio.solicitar("EMAIL", correo));

        verifyNoInteractions(usuarios);
        verify(email, never()).iniciar(any());
    }

    @Test
    @DisplayName("solicitar con una cuenta inexistente no falla ni inicia nada (no revela qué correos existen)")
    void solicitarCuentaInexistente() {
        when(usuarios.findByEmail(anyString())).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> servicio.solicitar("EMAIL", "nadie@test.invalid"));

        verify(email, never()).iniciar(any());
    }

    @ParameterizedTest
    @EnumSource(value = EstadoUsuario.class, names = {"EN_EVALUACION", "RECHAZADO", "BLOQUEADO"})
    @DisplayName("solicitar con cuenta no activa (en evaluación, rechazada o bloqueada) no inicia el desafío")
    void solicitarCuentaNoElegible(EstadoUsuario estado) {
        when(usuarios.findByEmail("ana@test.invalid")).thenReturn(Optional.of(usuario(estado)));

        assertDoesNotThrow(() -> servicio.solicitar("EMAIL", "ana@test.invalid"));

        verify(email, never()).iniciar(any());
    }

    @Test
    @DisplayName("solicitar no inicia el desafío si el método no aplica al usuario")
    void solicitarMetodoNoAplica() {
        Usuario u = usuario(EstadoUsuario.VALIDADO);
        when(usuarios.findByEmail("ana@test.invalid")).thenReturn(Optional.of(u));
        when(email.aplicaA(u)).thenReturn(false);

        servicio.solicitar("EMAIL", "ana@test.invalid");

        verify(email, never()).iniciar(any());
    }

    @Test
    @DisplayName("solicitar con un método desconocido responde METODO_NO_SOPORTADO")
    void solicitarMetodoDesconocido() {
        var ex = assertThrows(CambioPasswordInvalidoException.class,
                () -> servicio.solicitar("PALOMA", "ana@test.invalid"));

        assertCodigo("METODO_NO_SOPORTADO", ex);
        verifyNoInteractions(usuarios);
    }

    // ----------------------------------------------------------- restablecer

    @Test
    @DisplayName("restablecer con prueba válida cambia la contraseña del usuario dueño del token")
    void restablecerOk() {
        PruebaRecuperacion prueba = new PruebaRecuperacion(null, "tok");
        when(email.verificar(prueba)).thenReturn(Optional.of(3L));

        servicio.restablecer("EMAIL", prueba, "NuevaClave123", "NuevaClave123");

        verify(usuarioService).restablecerPassword(3L, "NuevaClave123");
    }

    @Test
    @DisplayName("restablecer sin método usa EMAIL")
    void restablecerMetodoPorDefecto() {
        PruebaRecuperacion prueba = new PruebaRecuperacion(null, "tok");
        when(email.verificar(prueba)).thenReturn(Optional.of(3L));

        servicio.restablecer(null, prueba, "NuevaClave123", "NuevaClave123");

        verify(usuarioService).restablecerPassword(3L, "NuevaClave123");
    }

    @Test
    @DisplayName("Si la confirmación no coincide se rechaza SIN gastar el token")
    void restablecerConfirmacionDistinta() {
        var ex = assertThrows(CambioPasswordInvalidoException.class, () -> servicio.restablecer(
                "EMAIL", new PruebaRecuperacion(null, "tok"), "NuevaClave123", "OtraClave456"));

        assertCodigo("PASSWORD_CONFIRMACION_DISTINTA", ex);
        verify(email, never()).verificar(any());
        verifyNoInteractions(usuarioService);
    }

    @Test
    @DisplayName("Si la contraseña nueva es nula se rechaza como confirmación distinta")
    void restablecerPasswordNula() {
        var ex = assertThrows(CambioPasswordInvalidoException.class, () -> servicio.restablecer(
                "EMAIL", new PruebaRecuperacion(null, "tok"), null, null));

        assertCodigo("PASSWORD_CONFIRMACION_DISTINTA", ex);
        verify(email, never()).verificar(any());
    }

    @Test
    @DisplayName("Token inválido, vencido o ya usado: ENLACE_RESET_INVALIDO y no se toca ninguna cuenta")
    void restablecerTokenInvalido() {
        when(email.verificar(any())).thenReturn(Optional.empty());

        var ex = assertThrows(CambioPasswordInvalidoException.class, () -> servicio.restablecer(
                "EMAIL", new PruebaRecuperacion(null, "malo"), "NuevaClave123", "NuevaClave123"));

        assertCodigo("ENLACE_RESET_INVALIDO", ex);
        verifyNoInteractions(usuarioService);
    }

    @Test
    @DisplayName("Si la cuenta ya no existe, el error es el mismo que para un enlace inválido")
    void restablecerCuentaEliminada() {
        when(email.verificar(any())).thenReturn(Optional.of(99L));
        org.mockito.Mockito.doThrow(new RecursoNoEncontradoException("Usuario no encontrado"))
                .when(usuarioService).restablecerPassword(anyLong(), anyString());

        var ex = assertThrows(CambioPasswordInvalidoException.class, () -> servicio.restablecer(
                "EMAIL", new PruebaRecuperacion(null, "tok"), "NuevaClave123", "NuevaClave123"));

        assertCodigo("ENLACE_RESET_INVALIDO", ex);
    }

    @Test
    @DisplayName("Los errores del cambio de contraseña (cuenta bloqueada, política) se propagan sin modificar")
    void restablecerPropagaErroresDelCambio() {
        when(email.verificar(any())).thenReturn(Optional.of(3L));
        var original = CambioPasswordInvalidoException.enlaceInvalido();
        org.mockito.Mockito.doThrow(original).when(usuarioService).restablecerPassword(3L, "NuevaClave123");

        var ex = assertThrows(CambioPasswordInvalidoException.class, () -> servicio.restablecer(
                "EMAIL", new PruebaRecuperacion(null, "tok"), "NuevaClave123", "NuevaClave123"));

        assertSame(original, ex);
    }

    @Test
    @DisplayName("restablecer con un método desconocido responde METODO_NO_SOPORTADO")
    void restablecerMetodoDesconocido() {
        var ex = assertThrows(CambioPasswordInvalidoException.class, () -> servicio.restablecer(
                "PALOMA", new PruebaRecuperacion(null, "tok"), "NuevaClave123", "NuevaClave123"));

        assertCodigo("METODO_NO_SOPORTADO", ex);
        verifyNoInteractions(usuarioService);
    }

    @Test
    @DisplayName("El mensaje de enlace inválido es el mismo para desconocido, vencido y usado")
    void mensajeUnicoDeEnlaceInvalido() {
        var ex = CambioPasswordInvalidoException.enlaceInvalido();

        assertEquals("ENLACE_RESET_INVALIDO", ex.getCodigo());
        assertTrue(ex.getMessage().contains("inválido o venció"));
    }

    @Test
    @DisplayName("La prueba se le pasa tal cual al método (con el correo y el secreto)")
    void restablecerPasaLaPrueba() {
        PruebaRecuperacion prueba = new PruebaRecuperacion("ana@test.invalid", "123456");
        when(email.verificar(prueba)).thenReturn(Optional.of(3L));

        servicio.restablecer("EMAIL", prueba, "NuevaClave123", "NuevaClave123");

        ArgumentCaptor<PruebaRecuperacion> capturada = ArgumentCaptor.forClass(PruebaRecuperacion.class);
        verify(email).verificar(capturada.capture());
        assertSame(prueba, capturada.getValue());
    }
}
