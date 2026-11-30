package com.example.DA2Back.integration;

import com.example.DA2Back.Seguridad.dato.*;
import com.example.DA2Back.Seguridad.dto.CambiarMiPasswordDTO;
import com.example.DA2Back.Seguridad.negocio.*;
import com.example.DA2Back.Seguridad.excepcion.RefreshTokenInvalidoException;
import com.example.DA2Back.notificacion.negocio.NotificacionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Solo H2 fijado por bean; no toma datasource ni credenciales locales. No imprime requests. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(CambiarMiPasswordIntegrationTest.Aislamiento.class)
class CambiarMiPasswordIntegrationTest {
    private static final String URL = "jdbc:h2:mem:cambio-password;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;LOCK_TIMEOUT=10000";
    private static final ObjectMapper JSON = new ObjectMapper();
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
    }

    @Autowired MockMvc mvc;
    @MockitoSpyBean UsuarioRepository usuarios;
    @MockitoSpyBean RefreshTokenRepository refresh;
    @MockitoBean AdminSeeder adminSeeder;
    @MockitoBean NotificacionService notificaciones;
    @Autowired IUsuarioService servicio;
    @Autowired ControlIntentosLoginService controlIntentos;
    @Autowired RefreshTokenService tokens;
    @Autowired BloqueoCredencialesService bloqueos;
    @Autowired JwtService jwt;
    @Autowired PasswordEncoder encoder;
    @MockitoSpyBean org.springframework.security.authentication.AuthenticationManager authenticationManager;
    @Autowired DataSource ds;
    @Autowired Environment environment;
    @Autowired PlatformTransactionManager txManager;
    @Autowired JdbcTemplate jdbc;
    private Usuario propio;
    private Usuario ajeno;

    @BeforeEach
    void preparar() throws Exception {
        try (var c = ds.getConnection()) {
            assertTrue(c.getMetaData().getURL().startsWith("jdbc:h2:mem:cambio-password"));
        }
        assertEquals("create-drop", environment.getProperty("spring.jpa.hibernate.ddl-auto"));
        assertEquals("false", environment.getProperty("spring.mail.host"));
        assertEquals("false", environment.getProperty("app.mensajeria.habilitada"));
        assertTrue(mockingDetails(adminSeeder).isMock(), "El seeder de arranque debe estar aislado por un mock");
        propio = crear(Rol.COMERCIO);
        ajeno = crear(Rol.REPARTIDOR);
    }

    private Usuario crear(Rol rol) {
        return usuarios.saveAndFlush(Usuario.builder().email(UUID.randomUUID()+"@password.invalid")
                .nombre("Cuenta").apellido("Ficticia").telefono("1155551234")
                .DNI(UUID.randomUUID().toString()).password(encoder.encode(anterior))
                .rol(rol).estado(EstadoUsuario.VALIDADO).tema(TemaInterfaz.OSCURO).build());
    }
    private Map<String,Object> cuerpo(String actual, String password, String confirmacion) {
        Map<String,Object> body = new HashMap<>();
        body.put("passwordActual", actual); body.put("passwordNuevo", password);
        body.put("confirmacionPassword", confirmacion); return body;
    }
    private ResultActions cambiar(Map<String,Object> body) throws Exception {
        return mvc.perform(patch("/usuarios/me/password").header("Authorization", "Bearer "+jwt.generateToken(propio))
                .contentType("application/json").content(JSON.writeValueAsString(body)));
    }
    private CambiarMiPasswordDTO dto() {
        var dto = new CambiarMiPasswordDTO(); dto.setPasswordActual(anterior);
        dto.setPasswordNuevo(nueva); dto.setConfirmacionPassword(nueva); return dto;
    }
    private boolean activos(Long id) {
        return refresh.findAll().stream().anyMatch(r -> r.getUsuarioId().equals(id) && !r.isRevocado());
    }
    private void originalIntacto() {
        assertTrue(encoder.matches(anterior, usuarios.findById(propio.getId()).orElseThrow().getPassword()),
                "La credencial original debe conservarse (valor omitido)");
        assertEquals(EstadoUsuario.VALIDADO, usuarios.findById(propio.getId()).orElseThrow().getEstado());
    }

    @ParameterizedTest @EnumSource(Rol.class)
    void cambiaConBCryptYRevocaTodasSusSesionesSinTocarOtrosRoles(Rol rol) throws Exception {
        propio.setRol(rol); usuarios.saveAndFlush(propio);
        String accessAnterior = jwt.generateToken(propio);
        String refreshAnterior = tokens.emitir(propio); tokens.emitir(propio); tokens.emitir(ajeno);
        long cantidad = usuarios.count();
        cambiar(cuerpo(anterior, nueva, nueva)).andExpect(status().isNoContent()).andExpect(content().string(""));
        Usuario guardado = usuarios.findById(propio.getId()).orElseThrow();
        assertInstanceOf(BCryptPasswordEncoder.class, encoder);
        assertTrue(guardado.getPassword().matches("\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}"), "BCrypt esperado (hash omitido)");
        assertTrue(encoder.matches(nueva, guardado.getPassword()));
        assertFalse(encoder.matches(anterior, guardado.getPassword()));
        assertTrue(!guardado.getPassword().equals(nueva), "Nunca persistir texto plano");
        assertEquals(propio.getEmail(), guardado.getEmail()); assertEquals(propio.getDNI(), guardado.getDNI());
        assertEquals(propio.getNombre(), guardado.getNombre()); assertEquals(propio.getApellido(), guardado.getApellido());
        assertEquals(propio.getTelefono(), guardado.getTelefono()); assertEquals(rol, guardado.getRol());
        assertEquals(TemaInterfaz.OSCURO, guardado.getTema()); assertEquals(EstadoUsuario.VALIDADO, guardado.getEstado());
        assertEquals(cantidad, usuarios.count()); assertFalse(activos(propio.getId())); assertTrue(activos(ajeno.getId()));
        assertTrue(encoder.matches(anterior, usuarios.findById(ajeno.getId()).orElseThrow().getPassword()));
        // Limitacion aceptada: el access anterior sigue siendo valido hasta su expiracion.
        mvc.perform(get("/usuarios/me").header("Authorization","Bearer "+accessAnterior)).andExpect(status().isOk());
        mvc.perform(post("/auth/refresh").contentType("application/json")
                .content(JSON.writeValueAsString(Map.of("refreshToken", refreshAnterior)))).andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/login").contentType("application/json")
                .content(JSON.writeValueAsString(Map.of("email",propio.getEmail(),"password",anterior))))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/login").contentType("application/json")
                .content(JSON.writeValueAsString(Map.of("email",propio.getEmail(),"password",nueva))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
        verifyNoInteractions(notificaciones);
    }

    @Test void actualIncorrectaEs400NoRevocaNiDisparaSemanticaDeRefresh() throws Exception {
        tokens.emitir(propio);
        cambiar(cuerpo(UUID.randomUUID().toString(),nueva,nueva)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_ACTUAL_INCORRECTA"));
        originalIntacto(); assertTrue(activos(propio.getId())); verifyNoInteractions(notificaciones);
    }
    @Test void confirmacionDistintaYNuevaIgualSeRechazan() throws Exception {
        cambiar(cuerpo(anterior,nueva,nueva+"x")).andExpect(status().isBadRequest());
        cambiar(cuerpo(anterior,anterior,anterior)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_SIN_CAMBIOS")); originalIntacto();
    }
    static Stream<Arguments> limites() {
        return Stream.of(Arguments.of("minimo", "a".repeat(7), false),
                Arguments.of("ocho", "a".repeat(8), true), Arguments.of("ascii72", "a".repeat(72), true),
                Arguments.of("ascii73", "a".repeat(73), false), Arguments.of("utf8-72", "é".repeat(36), true),
                Arguments.of("utf8-74", "é".repeat(37), false), Arguments.of("blanco", " ".repeat(8), false),
                Arguments.of("espacio-unicode", "\u2003".repeat(8), false),
                Arguments.of("nbsp-no-es-blank-java", "\u00a0".repeat(8), true));
    }
    @ParameterizedTest(name="{0}") @MethodSource("limites")
    void validaMinimoYBytesUtf8(String caso, String valor, boolean valido) throws Exception {
        cambiar(cuerpo(anterior,valor,valor)).andExpect(valido ? status().isNoContent() : status().isBadRequest());
        if (valido) assertTrue(encoder.matches(valor, usuarios.findById(propio.getId()).orElseThrow().getPassword()));
        else originalIntacto();
    }
    @ParameterizedTest @ValueSource(strings={"x", " ", "  antiguo  "})
    void noNormalizaNiImponeLaPoliticaNuevaALaCredencialAnterior(String legacy) throws Exception {
        propio.setPassword(encoder.encode(legacy)); usuarios.saveAndFlush(propio);
        cambiar(cuerpo(legacy,nueva,nueva)).andExpect(status().isNoContent());
    }
    @ParameterizedTest @ValueSource(strings={"id","usuarioId","email","rol","estado","password","tema"})
    void rechazaCamposAjenos(String campo) throws Exception {
        var body=cuerpo(anterior,nueva,nueva); body.put(campo,ajeno.getId());
        cambiar(body).andExpect(status().isBadRequest()); originalIntacto();
    }
    @ParameterizedTest @ValueSource(strings={"passwordActual","passwordNuevo","confirmacionPassword"})
    void rechazaCamposAusentesONulos(String campo) throws Exception {
        var body=cuerpo(anterior,nueva,nueva); body.remove(campo);
        cambiar(body).andExpect(status().isBadRequest()); body.put(campo,null);
        cambiar(body).andExpect(status().isBadRequest()); originalIntacto();
    }
    @Test void noAutenticadoYBearerInvalidoSon401() throws Exception {
        String body=JSON.writeValueAsString(cuerpo(anterior,nueva,nueva));
        mvc.perform(patch("/usuarios/me/password").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(patch("/usuarios/me/password").header("Authorization","Bearer invalido")
                .contentType("application/json").content(body)).andExpect(status().isUnauthorized()); originalIntacto();
    }
    @ParameterizedTest @EnumSource(value=EstadoUsuario.class,names={"BLOQUEADO","EN_EVALUACION","RECHAZADO"})
    void cuentaNoHabilitadaNoPuedeCambiar(EstadoUsuario estado) throws Exception {
        propio.setEstado(estado); usuarios.saveAndFlush(propio);
        cambiar(cuerpo(anterior,nueva,nueva)).andExpect(status().isUnauthorized());
        assertTrue(encoder.matches(anterior, usuarios.findById(propio.getId()).orElseThrow().getPassword()));
    }
    @Test void limitaIntentosSinBloquearLaCuentaNiNotificar() throws Exception {
        for(int i=0;i<5;i++) cambiar(cuerpo("incorrecta",nueva,nueva)).andExpect(status().isBadRequest());
        cambiar(cuerpo(anterior,nueva,nueva)).andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
        originalIntacto(); verifyNoInteractions(notificaciones);
    }
    @Test void falloDePersistenciaNoRevocaNiCambiaPassword() throws Exception {
        tokens.emitir(propio);
        doThrow(new DataIntegrityViolationException("Fallo simulado sin detalles"))
                .when(usuarios).saveAndFlush(any(Usuario.class));
        cambiar(cuerpo(anterior,nueva,nueva)).andExpect(status().isInternalServerError());
        originalIntacto(); assertTrue(activos(propio.getId()));
    }
    @Test void falloDuranteRevocacionRevierteInclusoElFlushDePasswordYLaRevocacionParcial() throws Exception {
        tokens.emitir(propio);
        doAnswer(inv -> {
            jdbc.update("update refresh_tokens set revocado=true where usuario_id=?",propio.getId());
            throw new DataIntegrityViolationException("Fallo simulado sin detalles");
        }).when(refresh).revocarTodosDelUsuario(propio.getId());
        cambiar(cuerpo(anterior,nueva,nueva)).andExpect(status().isInternalServerError());
        originalIntacto(); assertTrue(activos(propio.getId()));
    }
    @Test void resetAdministrativoCompartePoliticaYRevocaPeroSigueExclusivoDeAdmin() throws Exception {
        tokens.emitir(ajeno);
        var body=JSON.writeValueAsString(Map.of("passwordNuevo",nueva));
        String path="/usuarios/admin/"+ajeno.getId()+"/password";
        mvc.perform(patch(path).header("Authorization","Bearer "+jwt.generateToken(propio))
                .contentType("application/json").content(body)).andExpect(status().isForbidden());
        propio.setRol(Rol.ADMIN); usuarios.saveAndFlush(propio);
        mvc.perform(patch(path).header("Authorization","Bearer "+jwt.generateToken(propio))
                .contentType("application/json").content(JSON.writeValueAsString(Map.of("passwordNuevo","é".repeat(37)))))
                .andExpect(status().isBadRequest());
        mvc.perform(patch(path).header("Authorization","Bearer "+jwt.generateToken(propio))
                .contentType("application/json").content(body)).andExpect(status().isNoContent());
        assertTrue(encoder.matches(nueva,usuarios.findById(ajeno.getId()).orElseThrow().getPassword()));
        assertFalse(activos(ajeno.getId())); originalIntacto();
    }

    @Test void cambioNoExponePasswordsHashesNiRefreshEnLogs() throws Exception {
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        var captura=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        captura.start(); logger.addAppender(captura);
        String token=tokens.emitir(propio);
        try {
            cambiar(cuerpo(anterior,nueva,nueva)).andExpect(status().isNoContent());
            String hash=usuarios.findById(propio.getId()).orElseThrow().getPassword();
            boolean expuesto=captura.list.stream().map(e->e.getFormattedMessage())
                    .anyMatch(m->m.contains(anterior)||m.contains(nueva)||m.contains(token)||m.contains(hash));
            assertFalse(expuesto,"Se detectó un dato sensible en logs (valor omitido)");
        } finally { logger.detachAppender(captura); captura.stop(); }
    }


    private record ResultadoOrden(String primero, String segundo) { }

    private void esperar(CountDownLatch latch) {
        try { if(!latch.await(10,TimeUnit.SECONDS)) throw new AssertionError("No se alcanzó la barrera de concurrencia"); }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError("Prueba interrumpida"); }
    }

    /** Comprueba una espera real de la conexion indicada. Es evidencia especifica de H2. */
    private void esperarBloqueoH2(int esperando, int titular) {
        long fin=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(System.nanoTime()<fin) {
            var propietarios=jdbc.queryForList(
                    "select BLOCKER_ID from INFORMATION_SCHEMA.SESSIONS where SESSION_ID=?",Integer.class,esperando);
            if(propietarios.stream().anyMatch(id->id!=null&&id==titular)) return;
            java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
        fail("No se observó el bloqueo H2 esperado entre las conexiones de prueba");
    }

    private ResultadoOrden enOrden(java.util.function.Supplier<String> primera,
            java.util.function.Supplier<String> segunda, Class<? extends Throwable> rechazo) throws Exception {
        var tomado=new CountDownLatch(1); var liberar=new CountDownLatch(1); var iniciado=new CountDownLatch(1);
        var titular=new java.util.concurrent.atomic.AtomicInteger();
        var esperando=new java.util.concurrent.atomic.AtomicInteger();
        var pool=Executors.newFixedThreadPool(2);
        try {
            var uno=pool.submit(()->new TransactionTemplate(txManager).execute(s->{
                titular.set(jdbc.queryForObject("select SESSION_ID()",Integer.class));
                bloqueos.porId(propio.getId());
                String resultado=primera.get(); tomado.countDown(); esperar(liberar); return resultado;
            }));
            esperar(tomado);
            var dos=pool.submit(()->new TransactionTemplate(txManager).execute(s->{
                esperando.set(jdbc.queryForObject("select SESSION_ID()",Integer.class));
                iniciado.countDown(); return segunda.get();
            }));
            esperar(iniciado);
            esperarBloqueoH2(esperando.get(),titular.get());
            liberar.countDown();
            String resultado=uno.get(15,TimeUnit.SECONDS);
            if(rechazo!=null) {
                var error=assertThrows(ExecutionException.class,()->dos.get(15,TimeUnit.SECONDS));
                assertInstanceOf(rechazo,error.getCause());
                return new ResultadoOrden(resultado,null);
            }
            return new ResultadoOrden(resultado,dos.get(15,TimeUnit.SECONDS));
        } finally { liberar.countDown(); pool.shutdownNow(); }
    }

    private void resetear(String password) {
        var dto=new com.example.DA2Back.Seguridad.dto.CambiarPasswordAdminDTO();
        dto.setPasswordNuevo(password); servicio.resetearPasswordAdmin(propio.getId(),dto);
    }

    @Test void dosCambiosConcurrentesConLaMismaCredencialNoPuedenConfirmarseAmbos() throws Exception {
        enOrden(()->{servicio.cambiarMiPassword(propio.getEmail(),dto());return null;},
                ()->{servicio.cambiarMiPassword(propio.getEmail(),dto());return null;},
                com.example.DA2Back.Seguridad.excepcion.CambioPasswordInvalidoException.class);
        assertTrue(encoder.matches(nueva,usuarios.findById(propio.getId()).orElseThrow().getPassword()));
    }

    @Test void aparienciaNoPuedeReintroducirUnaCredencialObsoleta() throws Exception {
        var cargado=new CountDownLatch(1); var cambiado=new CountDownLatch(1);
        var pool=Executors.newSingleThreadExecutor();
        try {
            var tema=pool.submit(()->new TransactionTemplate(txManager).executeWithoutResult(s->{
                usuarios.findById(propio.getId()).orElseThrow(); cargado.countDown(); esperar(cambiado);
                servicio.actualizarTema(propio.getEmail(),TemaInterfaz.CLARO);
            }));
            esperar(cargado); servicio.cambiarMiPassword(propio.getEmail(),dto()); cambiado.countDown();
            tema.get(15,TimeUnit.SECONDS);
            var actualizado=usuarios.findById(propio.getId()).orElseThrow();
            assertTrue(encoder.matches(nueva,actualizado.getPassword())); assertEquals(TemaInterfaz.CLARO,actualizado.getTema());
        } finally { cambiado.countDown(); pool.shutdownNow(); }
    }

    @ParameterizedTest @ValueSource(ints={1,5})
    void loginHttpYaVerificadoNoEmiteSesionNiSumaIntentosSiLaPasswordCambio(int cantidad) throws Exception {
        var verificado=new CountDownLatch(cantidad); var continuar=new CountDownLatch(1);
        doAnswer(inv->{
            var autenticacion=(org.springframework.security.core.Authentication)inv.callRealMethod();
            verificado.countDown(); esperar(continuar); return autenticacion;
        }).when(authenticationManager).authenticate(any(org.springframework.security.core.Authentication.class));
        var pool=Executors.newFixedThreadPool(cantidad);
        try {
            var logins=new ArrayList<Future<?>>();
            for(int i=0;i<cantidad;i++) logins.add(pool.submit(()->{
                try {
                    mvc.perform(post("/auth/login").contentType("application/json")
                            .content(JSON.writeValueAsString(Map.of("email",propio.getEmail(),"password",anterior))))
                            .andExpect(status().isUnauthorized());
                } catch(Exception ex) { throw new RuntimeException("Falló la solicitud de prueba",ex); }
            }));
            esperar(verificado); servicio.cambiarMiPassword(propio.getEmail(),dto()); continuar.countDown();
            for(var login:logins) login.get(15,TimeUnit.SECONDS);
            assertFalse(activos(propio.getId()));
            assertEquals(0,controlIntentos.obtenerIntentosFallidos(propio.getEmail()));
            assertEquals(EstadoUsuario.VALIDADO,usuarios.findById(propio.getId()).orElseThrow().getEstado());
            verifyNoInteractions(notificaciones);
        } finally { continuar.countDown(); pool.shutdownNow(); }
    }

    @ParameterizedTest @ValueSource(strings={"LOGIN","REFRESH"})
    void cambioGanaLaCarreraYSesionAnteriorNoPuedeEmitirse(String tipo) throws Exception {
        String token=tokens.emitir(propio), hashAutenticado=propio.getPassword();
        enOrden(()->{servicio.cambiarMiPassword(propio.getEmail(),dto());return null;},
                ()->(tipo.equals("LOGIN")?tokens.emitirParaLogin(propio.getId(),hashAutenticado):tokens.rotar(token)).nuevoRefreshToken(),
                tipo.equals("LOGIN")?com.example.DA2Back.Seguridad.excepcion.CredencialesModificadasException.class:RefreshTokenInvalidoException.class);
        assertFalse(activos(propio.getId()));
        assertTrue(encoder.matches(nueva,usuarios.findById(propio.getId()).orElseThrow().getPassword()));
    }

    @ParameterizedTest @ValueSource(strings={"LOGIN","REFRESH"})
    void sesionGanaLaCarreraPeroElCambioPosteriorLaRevoca(String tipo) throws Exception {
        String token=tokens.emitir(propio), hashAutenticado=propio.getPassword();
        var resultado=enOrden(()->(tipo.equals("LOGIN")?tokens.emitirParaLogin(propio.getId(),hashAutenticado):tokens.rotar(token)).nuevoRefreshToken(),
                ()->{servicio.cambiarMiPassword(propio.getEmail(),dto());return null;},null);
        assertFalse(activos(propio.getId()));
        assertThrows(RefreshTokenInvalidoException.class,()->tokens.rotar(resultado.primero()));
    }

    @Test void resetAdministrativoAntesDeCambioPropioRechazaLaCredencialAnterior() throws Exception {
        tokens.emitir(propio);
        enOrden(()->{resetear(nueva);return null;},
                ()->{servicio.cambiarMiPassword(propio.getEmail(),dto());return null;},
                com.example.DA2Back.Seguridad.excepcion.CambioPasswordInvalidoException.class);
        assertTrue(encoder.matches(nueva,usuarios.findById(propio.getId()).orElseThrow().getPassword()));
        assertFalse(activos(propio.getId()));
    }

    @Test void cambioPropioAntesDeResetAdministrativoConservaElUltimoCambioAutorizado() throws Exception {
        String administrativa=UUID.randomUUID().toString(); tokens.emitir(propio);
        enOrden(()->{servicio.cambiarMiPassword(propio.getEmail(),dto());return null;},
                ()->{resetear(administrativa);return null;},null);
        assertTrue(encoder.matches(administrativa,usuarios.findById(propio.getId()).orElseThrow().getPassword()));
        assertFalse(activos(propio.getId()));
    }

    @Test void resetAdministrativoAntesDeRefreshRevocaLaSesionAnterior() throws Exception {
        String token=tokens.emitir(propio);
        enOrden(()->{resetear(nueva);return null;},()->tokens.rotar(token).nuevoRefreshToken(),RefreshTokenInvalidoException.class);
        assertFalse(activos(propio.getId()));
    }

    @Test void refreshAntesDeResetAdministrativoTambienQuedaRevocado() throws Exception {
        String token=tokens.emitir(propio);
        var resultado=enOrden(()->tokens.rotar(token).nuevoRefreshToken(),()->{resetear(nueva);return null;},null);
        assertFalse(activos(propio.getId()));
        assertThrows(RefreshTokenInvalidoException.class,()->tokens.rotar(resultado.primero()));
    }

    @Test void dosUsuariosDistintosPuedenConfirmarSinCompartirElLockDeUsuarioEnH2() throws Exception {
        tokens.emitir(propio);tokens.emitir(ajeno);
        var tomado=new CountDownLatch(1);var liberar=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        String administrativa=UUID.randomUUID().toString();
        try {
            var primero=pool.submit(()->new TransactionTemplate(txManager).executeWithoutResult(s->{
                servicio.cambiarMiPassword(propio.getEmail(),dto());tomado.countDown();esperar(liberar);
            }));
            esperar(tomado);
            var segundo=pool.submit(()->{
                var dto=new com.example.DA2Back.Seguridad.dto.CambiarPasswordAdminDTO();dto.setPasswordNuevo(administrativa);
                servicio.resetearPasswordAdmin(ajeno.getId(),dto);
            });
            // El segundo commit debe ocurrir mientras el primero todavia conserva su lock.
            segundo.get(5,TimeUnit.SECONDS); liberar.countDown(); primero.get(15,TimeUnit.SECONDS);
            assertTrue(encoder.matches(nueva,usuarios.findById(propio.getId()).orElseThrow().getPassword()));
            assertTrue(encoder.matches(administrativa,usuarios.findById(ajeno.getId()).orElseThrow().getPassword()));
            assertFalse(activos(propio.getId()));assertFalse(activos(ajeno.getId()));
        } finally {liberar.countDown();pool.shutdownNow();}
    }

    @Test void resetAdministrativoTambienReviertePasswordYRevocacionParcialAnteFallo() {
        tokens.emitir(propio);
        doAnswer(inv->{
            jdbc.update("update refresh_tokens set revocado=true where usuario_id=?",propio.getId());
            throw new DataIntegrityViolationException("Fallo simulado sin detalles");
        }).when(refresh).revocarTodosDelUsuario(propio.getId());
        assertThrows(DataIntegrityViolationException.class,()->resetear(nueva));
        originalIntacto();assertTrue(activos(propio.getId()));
    }
}
