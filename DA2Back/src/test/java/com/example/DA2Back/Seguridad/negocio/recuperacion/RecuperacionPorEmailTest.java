package com.example.DA2Back.Seguridad.negocio.recuperacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.DA2Back.Seguridad.dato.EstadoUsuario;
import com.example.DA2Back.Seguridad.dato.PasswordResetToken;
import com.example.DA2Back.Seguridad.dato.PasswordResetTokenRepository;
import com.example.DA2Back.Seguridad.dato.Rol;
import com.example.DA2Back.Seguridad.dato.Usuario;
import com.example.DA2Back.Seguridad.negocio.RefreshTokenService;
import com.example.DA2Back.notificacion.negocio.NotificacionService;

@ExtendWith(MockitoExtension.class)
class RecuperacionPorEmailTest {

    @Mock PasswordResetTokenRepository tokens;
    @Mock NotificacionService notificaciones;

    RecuperacionPorEmail metodo;
    Usuario usuario;

    @BeforeEach
    void preparar() {
        metodo = new RecuperacionPorEmail(tokens, notificaciones);
        usuario = Usuario.builder().id(7L).email("ana@test.invalid").nombre("Ana").apellido("Gomez")
                .DNI("123").telefono("1155551234").password("hash").rol(Rol.COMERCIO)
                .estado(EstadoUsuario.VALIDADO).build();
    }

    // ---------------------------------------------------------------- id

    @Test
    @DisplayName("El id del método es EMAIL")
    void idEsEmail() {
        assertEquals("EMAIL", metodo.id());
        assertEquals(RecuperacionPorEmail.METODO_ID, metodo.id());
    }

    @Test
    @DisplayName("Por defecto el método aplica a cualquier usuario")
    void aplicaAPorDefecto() {
        assertTrue(metodo.aplicaA(usuario));
    }

    // ------------------------------------------------------------- iniciar

    @Test
    @DisplayName("iniciar guarda solo el hash del token, con vencimiento a 30 minutos, y notifica el enlace")
    void iniciarGuardaHashYNotificaEnlace() {
        when(tokens.existeCreadoDesde(eq(7L), any())).thenReturn(false);
        Instant antes = Instant.now();

        metodo.iniciar(usuario);

        Instant despues = Instant.now();
        ArgumentCaptor<PasswordResetToken> guardado = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokens).save(guardado.capture());
        ArgumentCaptor<String> enlace = ArgumentCaptor.forClass(String.class);
        verify(notificaciones).notificarRecuperacionPassword(eq(usuario), enlace.capture());

        String prefijo = "http://localhost:3000/reset-password#token=";
        assertTrue(enlace.getValue().startsWith(prefijo), "El token va en el fragmento (#)");
        String tokenPlano = enlace.getValue().substring(prefijo.length());

        PasswordResetToken token = guardado.getValue();
        assertEquals(7L, token.getUsuarioId());
        assertEquals(RefreshTokenService.hash(tokenPlano), token.getTokenHash());
        assertNotEquals(tokenPlano, token.getTokenHash(), "Nunca se guarda el token en claro");
        assertEquals(64, token.getTokenHash().length());
        assertFalse(token.getCreadoEn().isBefore(antes));
        assertFalse(token.getCreadoEn().isAfter(despues));
        assertEquals(Duration.ofMinutes(30), Duration.between(token.getCreadoEn(), token.getExpiraEn()));
    }

    @Test
    @DisplayName("El token generado tiene 256 bits (43 caracteres base64url) y es distinto en cada pedido")
    void tokenAleatorioDe256Bits() {
        when(tokens.existeCreadoDesde(anyLong(), any())).thenReturn(false);

        metodo.iniciar(usuario);
        metodo.iniciar(usuario);

        ArgumentCaptor<String> enlaces = ArgumentCaptor.forClass(String.class);
        verify(notificaciones, org.mockito.Mockito.times(2)).notificarRecuperacionPassword(any(), enlaces.capture());
        String t1 = enlaces.getAllValues().get(0).split("#token=")[1];
        String t2 = enlaces.getAllValues().get(1).split("#token=")[1];
        assertEquals(43, t1.length());
        assertTrue(t1.matches("[A-Za-z0-9_-]{43}"));
        assertNotEquals(t1, t2);
    }

    @Test
    @DisplayName("Un enlace nuevo invalida el anterior: se borran los tokens del usuario antes de guardar el nuevo")
    void iniciarInvalidaElAnterior() {
        when(tokens.existeCreadoDesde(eq(7L), any())).thenReturn(false);

        metodo.iniciar(usuario);

        InOrder orden = inOrder(tokens);
        orden.verify(tokens).eliminarDelUsuario(7L);
        orden.verify(tokens).save(any(PasswordResetToken.class));
    }

    @Test
    @DisplayName("Anti-spam: si ya hay un enlace pedido hace menos de 60 s no se crea ni se envía otro")
    void iniciarRespetaLaEspera() {
        when(tokens.existeCreadoDesde(eq(7L), any())).thenReturn(true);
        Instant antes = Instant.now();

        metodo.iniciar(usuario);

        ArgumentCaptor<Instant> desde = ArgumentCaptor.forClass(Instant.class);
        verify(tokens).existeCreadoDesde(eq(7L), desde.capture());
        long segundos = Duration.between(desde.getValue(), antes).getSeconds();
        assertTrue(segundos >= 59 && segundos <= 61, "La ventana anti-spam es de ~60 s, fue " + segundos);
        verify(tokens, never()).eliminarDelUsuario(anyLong());
        verify(tokens, never()).save(any());
        verifyNoInteractions(notificaciones);
    }

    @Test
    @DisplayName("La expiración y la espera salen de la configuración")
    void iniciarUsaLaConfiguracion() {
        ReflectionTestUtils.setField(metodo, "expiracionMinutos", 5L);
        ReflectionTestUtils.setField(metodo, "esperaSegundos", 10L);
        when(tokens.existeCreadoDesde(eq(7L), any())).thenReturn(false);

        metodo.iniciar(usuario);

        ArgumentCaptor<PasswordResetToken> guardado = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokens).save(guardado.capture());
        assertEquals(Duration.ofMinutes(5),
                Duration.between(guardado.getValue().getCreadoEn(), guardado.getValue().getExpiraEn()));
    }

    @Test
    @DisplayName("El enlace sale de app.frontend-url y no duplica la barra final")
    void enlaceUsaFrontendUrlConfigurada() {
        ReflectionTestUtils.setField(metodo, "frontendUrl", "https://app.logired.test/");
        when(tokens.existeCreadoDesde(anyLong(), any())).thenReturn(false);

        metodo.iniciar(usuario);

        ArgumentCaptor<String> enlace = ArgumentCaptor.forClass(String.class);
        verify(notificaciones).notificarRecuperacionPassword(eq(usuario), enlace.capture());
        assertTrue(enlace.getValue().startsWith("https://app.logired.test/reset-password#token="));
        assertFalse(enlace.getValue().contains("//reset-password"));
    }

    // ------------------------------------------------------------ verificar

    @Test
    @DisplayName("verificar con prueba nula, secreto nulo o en blanco devuelve vacío sin consultar la base")
    void verificarEntradasInvalidas() {
        assertTrue(metodo.verificar(null).isEmpty());
        assertTrue(metodo.verificar(new PruebaRecuperacion(null, null)).isEmpty());
        assertTrue(metodo.verificar(new PruebaRecuperacion(null, "")).isEmpty());
        assertTrue(metodo.verificar(new PruebaRecuperacion(null, "   ")).isEmpty());
        verifyNoInteractions(tokens);
    }

    @Test
    @DisplayName("verificar con token vigente devuelve el usuario y lo consume (uso único)")
    void verificarTokenVigenteLoConsume() {
        String plano = "token-de-prueba";
        String hash = RefreshTokenService.hash(plano);
        when(tokens.findUsuarioIdVigente(eq(hash), any())).thenReturn(Optional.of(7L));
        when(tokens.consumir(eq(hash), any())).thenReturn(1);

        Optional<Long> resultado = metodo.verificar(new PruebaRecuperacion(null, plano));

        assertEquals(Optional.of(7L), resultado);
        verify(tokens).consumir(eq(hash), any());
    }

    @Test
    @DisplayName("verificar ignora espacios alrededor del token")
    void verificarHaceTrim() {
        String hash = RefreshTokenService.hash("abc");
        when(tokens.findUsuarioIdVigente(eq(hash), any())).thenReturn(Optional.of(7L));
        when(tokens.consumir(eq(hash), any())).thenReturn(1);

        assertEquals(Optional.of(7L), metodo.verificar(new PruebaRecuperacion(null, "  abc  ")));
    }

    @Test
    @DisplayName("verificar con token desconocido o vencido devuelve vacío y no consume nada")
    void verificarTokenNoVigente() {
        when(tokens.findUsuarioIdVigente(anyString(), any())).thenReturn(Optional.empty());

        assertTrue(metodo.verificar(new PruebaRecuperacion(null, "desconocido")).isEmpty());
        verify(tokens, never()).consumir(anyString(), any());
    }

    @Test
    @DisplayName("Carrera: si otro pedido consumió el token entre la consulta y el borrado, devuelve vacío")
    void verificarPierdeLaCarrera() {
        when(tokens.findUsuarioIdVigente(anyString(), any())).thenReturn(Optional.of(7L));
        when(tokens.consumir(anyString(), any())).thenReturn(0);

        assertTrue(metodo.verificar(new PruebaRecuperacion(null, "token")).isEmpty());
    }

    @Test
    @DisplayName("PruebaRecuperacion.toString no filtra el secreto ni el correo")
    void pruebaNoFiltraSecreto() {
        String texto = new PruebaRecuperacion("ana@test.invalid", "super-secreto").toString();
        assertFalse(texto.contains("super-secreto"));
        assertFalse(texto.contains("ana@test.invalid"));
    }
}