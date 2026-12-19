package com.example.DA2Back.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.example.DA2Back.Seguridad.dato.EstadoUsuario;
import com.example.DA2Back.Seguridad.dato.PasswordResetToken;
import com.example.DA2Back.Seguridad.dato.PasswordResetTokenRepository;
import com.example.DA2Back.Seguridad.dato.RefreshTokenRepository;
import com.example.DA2Back.Seguridad.dato.Rol;
import com.example.DA2Back.Seguridad.dato.Usuario;
import com.example.DA2Back.Seguridad.dato.UsuarioRepository;
import com.example.DA2Back.Seguridad.negocio.AdminSeeder;
import com.example.DA2Back.Seguridad.negocio.RefreshTokenService;
import com.example.DA2Back.notificacion.negocio.NotificacionService;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.sql.DataSource;

/**
 * Flujo completo "olvidé mi contraseña" contra H2 en memoria: POST /auth/forgot-password,
 * GET /auth/recovery-methods y POST /auth/reset-password. El envío de correo está mockeado
 * y de ahí se captura el enlace (el token en claro nunca se guarda en la base).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(RecuperarPasswordIntegrationTest.Aislamiento.class)
class RecuperarPasswordIntegrationTest {

    private static final String URL = "jdbc:h2:mem:recuperar-password;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;LOCK_TIMEOUT=10000";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String PREFIJO_ENLACE = "http://localhost:3000/reset-password#token=";
    private static final String MENSAJE_202 =
            "Si el correo está registrado, te enviamos un enlace para restablecer la contraseña.";

    private final String anterior = UUID.randomUUID().toString();
    private final String nueva = UUID.randomUUID().toString();

    @TestConfiguration(proxyBeanMethods = false)
    static class Aislamiento {
        @Bean DataSource dataSource() { return new DriverManagerDataSource(URL, "sa", ""); }
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", () -> URL);
        p.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        p.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.H2Dialect");
        p.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        p.add("spring.mail.host", () -> "false");
        p.add("app.mensajeria.habilitada", () -> "false");
        p.add("app.mensajeria.broker-embebido", () -> "false");
        p.add("spring.jms.listener.auto-startup", () -> "false");
        p.add("app.mapas.proveedor", () -> "local");
        p.add("app.frontend-url", () -> "http://localhost:3000");
    }

    @Autowired MockMvc mvc;
    @Autowired UsuarioRepository usuarios;
    @Autowired RefreshTokenRepository refresh;
    @Autowired PasswordResetTokenRepository resetTokens;
    @Autowired RefreshTokenService tokens;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource ds;
    @MockitoBean AdminSeeder adminSeeder;
    @MockitoBean NotificacionService notificaciones;

    private Usuario ana;
    private Usuario otro;

    @BeforeEach
    void preparar() throws Exception {
        try (var c = ds.getConnection()) {
            assertTrue(c.getMetaData().getURL().startsWith("jdbc:h2:mem:recuperar-password"));
        }
        assertTrue(mockingDetails(adminSeeder).isMock(), "El seeder de arranque debe estar aislado por un mock");
        reset(notificaciones);
        jdbc.update("delete from password_reset_tokens");
        ana = crear(EstadoUsuario.VALIDADO);
        otro = crear(EstadoUsuario.VALIDADO);
    }

    // ------------------------------------------------------------- helpers

    private Usuario crear(EstadoUsuario estado) {
        return usuarios.saveAndFlush(Usuario.builder().email(UUID.randomUUID() + "@recupero.invalid")
                .nombre("Cuenta").apellido("Ficticia").telefono("1155551234")
                .DNI(UUID.randomUUID().toString()).password(encoder.encode(anterior))
                .rol(Rol.COMERCIO).estado(estado).build());
    }

    private ResultActions olvide(Map<String, Object> body) throws Exception {
        return mvc.perform(post("/auth/forgot-password").contentType("application/json")
                .content(JSON.writeValueAsString(body)));
    }

    private ResultActions olvide(String email) throws Exception {
        return olvide(Map.of("email", email));
    }

    private Map<String, Object> cuerpoReset(String token, String password, String confirmacion) {
        Map<String, Object> body = new HashMap<>();
        body.put("token", token);
        body.put("passwordNuevo", password);
        body.put("confirmacionPassword", confirmacion);
        return body;
    }

    private ResultActions restablecer(Map<String, Object> body) throws Exception {
        return mvc.perform(post("/auth/reset-password").contentType("application/json")
                .content(JSON.writeValueAsString(body)));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/auth/login").contentType("application/json")
                .content(JSON.writeValueAsString(Map.of("email", email, "password", password))));
    }

    /** Pide el enlace para {@code u} y devuelve el token en claro que se habría enviado por correo. */
    private String pedirToken(Usuario u) throws Exception {
        reset(notificaciones);
        olvide(u.getEmail()).andExpect(status().isAccepted());
        ArgumentCaptor<String> enlace = ArgumentCaptor.forClass(String.class);
        verify(notificaciones).notificarRecuperacionPassword(any(Usuario.class), enlace.capture());
        assertTrue(enlace.getValue().startsWith(PREFIJO_ENLACE));
        return enlace.getValue().substring(PREFIJO_ENLACE.length());
    }

    private long tokensDe(Usuario u) {
        return jdbc.queryForObject("select count(*) from password_reset_tokens where usuario_id = ?",
                Long.class, u.getId());
    }

    private PasswordResetToken tokenEntidadDe(Usuario u) {
        return resetTokens.findAll().stream().filter(t -> t.getUsuarioId().equals(u.getId()))
                .findFirst().orElseThrow();
    }

    private boolean activos(Long usuarioId) {
        return refresh.findAll().stream().anyMatch(r -> r.getUsuarioId().equals(usuarioId) && !r.isRevocado());
    }

    private void passwordOriginalIntacta(Usuario u) {
        assertTrue(encoder.matches(anterior, usuarios.findById(u.getId()).orElseThrow().getPassword()),
                "La contraseña original debe conservarse");
    }

    // ------------------------------------------------- GET /auth/recovery-methods

    @Test
    @DisplayName("GET /auth/recovery-methods es público y lista EMAIL")
    void metodosDeRecuperacion() throws Exception {
        mvc.perform(get("/auth/recovery-methods"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metodos").isArray())
                .andExpect(jsonPath("$.metodos[0]").value("EMAIL"));
    }

    // --------------------------------------------- POST /auth/forgot-password

    @Test
    @DisplayName("Cuenta activa: 202, mensaje genérico, un token hasheado en la base y correo con el enlace")
    void forgotPasswordCuentaActiva() throws Exception {
        olvide(ana.getEmail()).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_202));

        ArgumentCaptor<String> enlace = ArgumentCaptor.forClass(String.class);
        verify(notificaciones).notificarRecuperacionPassword(
                org.mockito.ArgumentMatchers.argThat(u -> u.getId().equals(ana.getId())), enlace.capture());
        String plano = enlace.getValue().substring(PREFIJO_ENLACE.length());

        assertEquals(1, tokensDe(ana));
        String hashGuardado = jdbc.queryForObject(
                "select token_hash from password_reset_tokens where usuario_id = ?", String.class, ana.getId());
        assertEquals(RefreshTokenService.hash(plano), hashGuardado);
        assertFalse(plano.equals(hashGuardado), "El token no se guarda en claro");
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from password_reset_tokens where token_hash = ?", Long.class, plano));
    }

    @Test
    @DisplayName("El token vence a los 30 minutos")
    void forgotPasswordVenceA30Minutos() throws Exception {
        olvide(ana.getEmail()).andExpect(status().isAccepted());

        var token = tokenEntidadDe(ana);
        Instant creado = token.getCreadoEn();
        Instant expira = token.getExpiraEn();
        assertEquals(30 * 60, expira.getEpochSecond() - creado.getEpochSecond());
    }

    @Test
    @DisplayName("Cuenta inexistente: misma respuesta 202 que una existente, sin token ni correo")
    void forgotPasswordCuentaInexistenteNoRevelaNada() throws Exception {
        String existente = olvide(ana.getEmail()).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        reset(notificaciones);

        String inexistente = olvide("nadie-" + UUID.randomUUID() + "@recupero.invalid")
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();

        assertEquals(existente, inexistente);
        verifyNoInteractions(notificaciones);
    }

    @ParameterizedTest
    @EnumSource(value = EstadoUsuario.class, names = {"EN_EVALUACION", "RECHAZADO", "BLOQUEADO"})
    @DisplayName("Cuenta no activa: 202 idéntico, pero no se crea token ni se envía correo")
    void forgotPasswordCuentaNoElegible(EstadoUsuario estado) throws Exception {
        Usuario inactivo = crear(estado);

        olvide(inactivo.getEmail()).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_202));

        assertEquals(0, tokensDe(inactivo));
        verifyNoInteractions(notificaciones);
    }

    @Test
    @DisplayName("Un correo con espacios alrededor no pasa la validación del formato: 400")
    void forgotPasswordCorreoConEspacios() throws Exception {
        olvide(Map.of("email", "  " + ana.getEmail() + "  ")).andExpect(status().isBadRequest());

        verifyNoInteractions(notificaciones);
    }

    @Test
    @DisplayName("Anti-spam: dos pedidos seguidos generan un único token y un único correo")
    void forgotPasswordAntiSpam() throws Exception {
        olvide(ana.getEmail()).andExpect(status().isAccepted());
        olvide(ana.getEmail()).andExpect(status().isAccepted());

        assertEquals(1, tokensDe(ana));
        verify(notificaciones, times(1)).notificarRecuperacionPassword(any(), any());
    }

    @Test
    @DisplayName("Pasada la espera, un enlace nuevo invalida el anterior")
    void forgotPasswordNuevoEnlaceInvalidaElAnterior() throws Exception {
        String primero = pedirToken(ana);
        var viejo = tokenEntidadDe(ana);
        viejo.setCreadoEn(Instant.now().minusSeconds(120));
        resetTokens.saveAndFlush(viejo);

        String segundo = pedirToken(ana);

        assertEquals(1, tokensDe(ana));
        restablecer(cuerpoReset(primero, nueva, nueva)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ENLACE_RESET_INVALIDO"));
        restablecer(cuerpoReset(segundo, nueva, nueva)).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("Los tokens de un usuario no afectan a los de otro")
    void forgotPasswordAislaUsuarios() throws Exception {
        pedirToken(ana);
        pedirToken(otro);

        assertEquals(1, tokensDe(ana));
        assertEquals(1, tokensDe(otro));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "no-es-un-correo", "sin@arroba@doble"})
    @DisplayName("Correo vacío o con formato inválido: 400")
    void forgotPasswordCorreoInvalido(String correo) throws Exception {
        olvide(correo).andExpect(status().isBadRequest());

        verifyNoInteractions(notificaciones);
    }

    @Test
    @DisplayName("Correo faltante, nulo o demasiado largo: 400")
    void forgotPasswordCorreoFaltanteONulo() throws Exception {
        olvide(Map.of()).andExpect(status().isBadRequest());
        Map<String, Object> nulo = new HashMap<>();
        nulo.put("email", null);
        olvide(nulo).andExpect(status().isBadRequest());
        olvide("a".repeat(250) + "@x.com").andExpect(status().isBadRequest());
        verifyNoInteractions(notificaciones);
    }

    @Test
    @DisplayName("Método no soportado: 400 METODO_NO_SOPORTADO; método con formato inválido: 400")
    void forgotPasswordMetodo() throws Exception {
        olvide(Map.of("email", ana.getEmail(), "metodo", "SMS")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("METODO_NO_SOPORTADO"));
        olvide(Map.of("email", ana.getEmail(), "metodo", "EMAIL;drop")).andExpect(status().isBadRequest());
        olvide(Map.of("email", ana.getEmail(), "metodo", "a".repeat(33))).andExpect(status().isBadRequest());
        verifyNoInteractions(notificaciones);
    }

    @Test
    @DisplayName("El método EMAIL se acepta en cualquier combinación de mayúsculas")
    void forgotPasswordMetodoEmailExplicito() throws Exception {
        olvide(Map.of("email", ana.getEmail(), "metodo", "email")).andExpect(status().isAccepted());

        verify(notificaciones).notificarRecuperacionPassword(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"id", "rol", "estado", "password", "usuarioId"})
    @DisplayName("Campos ajenos en el cuerpo se rechazan con 400")
    void forgotPasswordRechazaCamposAjenos(String campo) throws Exception {
        olvide(Map.of("email", ana.getEmail(), campo, "x")).andExpect(status().isBadRequest());

        verifyNoInteractions(notificaciones);
    }

    @Test
    @DisplayName("forgot-password es público: no pide Authorization")
    void forgotPasswordEsPublico() throws Exception {
        olvide(ana.getEmail()).andExpect(status().isAccepted());
    }

    // ---------------------------------------------- POST /auth/reset-password

    @Test
    @DisplayName("Reset OK: 204, BCrypt, login con la nueva, la vieja deja de servir y se revocan las sesiones")
    void resetOk() throws Exception {
        String refreshAnterior = tokens.emitir(ana);
        tokens.emitir(ana);
        tokens.emitir(otro);
        String token = pedirToken(ana);

        restablecer(cuerpoReset(token, nueva, nueva)).andExpect(status().isNoContent())
                .andExpect(content().string(""));

        Usuario guardado = usuarios.findById(ana.getId()).orElseThrow();
        assertTrue(guardado.getPassword().matches("\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}"), "Se espera BCrypt");
        assertTrue(encoder.matches(nueva, guardado.getPassword()));
        assertFalse(nueva.equals(guardado.getPassword()), "Nunca texto plano");
        assertEquals(ana.getEmail(), guardado.getEmail());
        assertEquals(EstadoUsuario.VALIDADO, guardado.getEstado());

        assertFalse(activos(ana.getId()), "Se revocan todas las sesiones de la cuenta");
        assertTrue(activos(otro.getId()), "Las sesiones de otros usuarios no se tocan");
        passwordOriginalIntacta(otro);
        mvc.perform(post("/auth/refresh").contentType("application/json")
                .content(JSON.writeValueAsString(Map.of("refreshToken", refreshAnterior))))
                .andExpect(status().isUnauthorized());

        login(ana.getEmail(), anterior).andExpect(status().isUnauthorized());
        login(ana.getEmail(), nueva).andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
        assertEquals(0, tokensDe(ana), "El token se consumió");
    }

    @Test
    @DisplayName("Reset es de un solo uso: reutilizar el mismo token da 400 ENLACE_RESET_INVALIDO")
    void resetUnSoloUso() throws Exception {
        String token = pedirToken(ana);
        restablecer(cuerpoReset(token, nueva, nueva)).andExpect(status().isNoContent());

        String otraNueva = UUID.randomUUID().toString();
        restablecer(cuerpoReset(token, otraNueva, otraNueva)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ENLACE_RESET_INVALIDO"));

        assertTrue(encoder.matches(nueva, usuarios.findById(ana.getId()).orElseThrow().getPassword()));
    }

    @Test
    @DisplayName("Token inexistente: 400 ENLACE_RESET_INVALIDO y nada cambia")
    void resetTokenInexistente() throws Exception {
        restablecer(cuerpoReset("token-que-no-existe", nueva, nueva)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ENLACE_RESET_INVALIDO"));

        passwordOriginalIntacta(ana);
    }

    @Test
    @DisplayName("Token vencido: 400 ENLACE_RESET_INVALIDO y la contraseña no cambia")
    void resetTokenVencido() throws Exception {
        String token = pedirToken(ana);
        var vencido = tokenEntidadDe(ana);
        vencido.setExpiraEn(Instant.now().minusSeconds(1));
        resetTokens.saveAndFlush(vencido);

        restablecer(cuerpoReset(token, nueva, nueva)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ENLACE_RESET_INVALIDO"));

        passwordOriginalIntacta(ana);
    }

    @Test
    @DisplayName("El token con espacios alrededor igual se acepta")
    void resetTokenConEspacios() throws Exception {
        String token = pedirToken(ana);

        restablecer(cuerpoReset("  " + token + "  ", nueva, nueva)).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("Un token de un usuario solo cambia la contraseña de ese usuario")
    void resetSoloAfectaAlDuenioDelToken() throws Exception {
        String token = pedirToken(ana);

        restablecer(cuerpoReset(token, nueva, nueva)).andExpect(status().isNoContent());

        passwordOriginalIntacta(otro);
        assertTrue(encoder.matches(nueva, usuarios.findById(ana.getId()).orElseThrow().getPassword()));
    }

    @Test
    @DisplayName("Confirmación distinta: 400 y el token NO se gasta (se puede reintentar)")
    void resetConfirmacionDistintaNoGastaElToken() throws Exception {
        String token = pedirToken(ana);

        restablecer(cuerpoReset(token, nueva, nueva + "x")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_CONFIRMACION_DISTINTA"));

        passwordOriginalIntacta(ana);
        assertEquals(1, tokensDe(ana));
        restablecer(cuerpoReset(token, nueva, nueva)).andExpect(status().isNoContent());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1234567", "         ", "\u2003\u2003\u2003\u2003\u2003\u2003\u2003\u2003"})
    @DisplayName("Contraseña nueva corta o en blanco: 400 y el token no se gasta")
    void resetPasswordInvalida(String debil) throws Exception {
        String token = pedirToken(ana);

        restablecer(cuerpoReset(token, debil, debil)).andExpect(status().isBadRequest());

        passwordOriginalIntacta(ana);
        assertEquals(1, tokensDe(ana));
    }

    @Test
    @DisplayName("Límites de la política: 8 caracteres es válido; 72 bytes UTF-8 es válido; 73 no")
    void resetLimitesDePassword() throws Exception {
        String token = pedirToken(ana);
        restablecer(cuerpoReset(token, "a".repeat(73), "a".repeat(73))).andExpect(status().isBadRequest());
        restablecer(cuerpoReset(token, "é".repeat(37), "é".repeat(37))).andExpect(status().isBadRequest());
        assertEquals(1, tokensDe(ana));

        restablecer(cuerpoReset(token, "é".repeat(36), "é".repeat(36))).andExpect(status().isNoContent());
        assertTrue(encoder.matches("é".repeat(36), usuarios.findById(ana.getId()).orElseThrow().getPassword()));

        String token2 = pedirTokenDespuesDeEspera(ana);
        restablecer(cuerpoReset(token2, "a".repeat(8), "a".repeat(8))).andExpect(status().isNoContent());
    }

    private String pedirTokenDespuesDeEspera(Usuario u) throws Exception {
        jdbc.update("delete from password_reset_tokens where usuario_id = ?", u.getId());
        return pedirToken(u);
    }

    @Test
    @DisplayName("Campos obligatorios: sin token, sin contraseña o sin confirmación es 400")
    void resetCamposObligatorios() throws Exception {
        String token = pedirToken(ana);

        restablecer(cuerpoReset(null, nueva, nueva)).andExpect(status().isBadRequest());
        restablecer(cuerpoReset("", nueva, nueva)).andExpect(status().isBadRequest());
        restablecer(cuerpoReset("   ", nueva, nueva)).andExpect(status().isBadRequest());
        restablecer(cuerpoReset(token, null, nueva)).andExpect(status().isBadRequest());
        restablecer(cuerpoReset(token, nueva, null)).andExpect(status().isBadRequest());
        restablecer(Map.of()).andExpect(status().isBadRequest());

        passwordOriginalIntacta(ana);
        assertEquals(1, tokensDe(ana));
    }

    @Test
    @DisplayName("Token de más de 128 caracteres: 400")
    void resetTokenDemasiadoLargo() throws Exception {
        restablecer(cuerpoReset("t".repeat(129), nueva, nueva)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Método inválido en reset: 400; método no soportado: 400 METODO_NO_SOPORTADO")
    void resetMetodo() throws Exception {
        String token = pedirToken(ana);
        Map<String, Object> body = cuerpoReset(token, nueva, nueva);

        body.put("metodo", "SMS");
        restablecer(body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("METODO_NO_SOPORTADO"));
        body.put("metodo", "EMAIL;--");
        restablecer(body).andExpect(status().isBadRequest());

        assertEquals(1, tokensDe(ana));
        body.put("metodo", "EMAIL");
        restablecer(body).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("El correo opcional del reset debe tener formato válido")
    void resetCorreoOpcional() throws Exception {
        String token = pedirToken(ana);
        Map<String, Object> body = cuerpoReset(token, nueva, nueva);

        body.put("email", "no-es-correo");
        restablecer(body).andExpect(status().isBadRequest());
        body.put("email", ana.getEmail());
        restablecer(body).andExpect(status().isNoContent());
    }

    @ParameterizedTest
    @ValueSource(strings = {"id", "usuarioId", "rol", "estado", "password"})
    @DisplayName("Campos ajenos en reset se rechazan con 400 y no cambian nada")
    void resetRechazaCamposAjenos(String campo) throws Exception {
        String token = pedirToken(ana);
        Map<String, Object> body = cuerpoReset(token, nueva, nueva);
        body.put(campo, otro.getId());

        restablecer(body).andExpect(status().isBadRequest());

        passwordOriginalIntacta(ana);
        passwordOriginalIntacta(otro);
        assertEquals(1, tokensDe(ana));
    }

    @Test
    @DisplayName("Cuenta bloqueada después de pedir el enlace: 400 ENLACE_RESET_INVALIDO y no se cambia la contraseña")
    void resetCuentaBloqueadaDespuesDeSolicitar() throws Exception {
        String token = pedirToken(ana);
        ana.setEstado(EstadoUsuario.BLOQUEADO);
        usuarios.saveAndFlush(ana);

        restablecer(cuerpoReset(token, nueva, nueva)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ENLACE_RESET_INVALIDO"));

        passwordOriginalIntacta(ana);
        assertEquals(1, tokensDe(ana), "La transacción revierte y el token no se gasta");
    }

    @Test
    @DisplayName("Cuenta desactivada (rechazada) después de pedir el enlace: no se puede restablecer")
    void resetCuentaRechazadaDespuesDeSolicitar() throws Exception {
        String token = pedirToken(ana);
        ana.setEstado(EstadoUsuario.RECHAZADO);
        usuarios.saveAndFlush(ana);

        restablecer(cuerpoReset(token, nueva, nueva)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ENLACE_RESET_INVALIDO"));

        passwordOriginalIntacta(ana);
    }

    @Test
    @DisplayName("reset-password es público y no exige sesión previa")
    void resetEsPublico() throws Exception {
        restablecer(cuerpoReset("cualquiera", nueva, nueva)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Concurrencia: con el mismo token en dos pedidos simultáneos solo uno gana")
    void resetConcurrenteSoloUnoGana() throws Exception {
        String token = pedirToken(ana);
        String claveA = UUID.randomUUID().toString();
        String claveB = UUID.randomUUID().toString();
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Callable<Integer>> tareas = List.of(
                    () -> { salida.await(); return restablecer(cuerpoReset(token, claveA, claveA)).andReturn().getResponse().getStatus(); },
                    () -> { salida.await(); return restablecer(cuerpoReset(token, claveB, claveB)).andReturn().getResponse().getStatus(); });
            List<Future<Integer>> futuros = tareas.stream().map(pool::submit).toList();
            salida.countDown();
            int ok = 0;
            for (Future<Integer> f : futuros) {
                if (f.get() == 204) ok++;
            }
            assertEquals(1, ok, "Exactamente un pedido consume el token; el otro no puede devolver 204");
        } finally {
            pool.shutdownNow();
        }
        String guardada = usuarios.findById(ana.getId()).orElseThrow().getPassword();
        assertTrue(encoder.matches(claveA, guardada) ^ encoder.matches(claveB, guardada),
                "La contraseña final es la de uno solo de los pedidos");
        assertEquals(0, tokensDe(ana));
    }

    @Test
    @DisplayName("El repositorio solo ve como vigentes los tokens no vencidos")
    void repositorioVigencia() throws Exception {
        String token = pedirToken(ana);
        String hash = RefreshTokenService.hash(token);

        assertEquals(ana.getId(), resetTokens.findUsuarioIdVigente(hash, Instant.now()).orElseThrow());
        assertTrue(resetTokens.findUsuarioIdVigente(hash, Instant.now().plusSeconds(31 * 60)).isEmpty());
        assertTrue(resetTokens.findUsuarioIdVigente(RefreshTokenService.hash("otro"), Instant.now()).isEmpty());
        assertTrue(resetTokens.existeCreadoDesde(ana.getId(), Instant.now().minusSeconds(60)));
        assertFalse(resetTokens.existeCreadoDesde(ana.getId(), Instant.now().plusSeconds(60)));
        assertFalse(resetTokens.existeCreadoDesde(otro.getId(), Instant.now().minusSeconds(60)));
    }
}