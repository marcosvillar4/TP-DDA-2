package com.example.DA2Back.integration;

import com.example.DA2Back.Seguridad.dato.*;
import com.example.DA2Back.Seguridad.negocio.AdminSeeder;
import com.example.DA2Back.Seguridad.negocio.JwtService;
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
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(MiPerfilIntegrationTest.Aislamiento.class)
class MiPerfilIntegrationTest {
    private static final String URL = "jdbc:h2:mem:mi-perfil;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE";
    private static final ObjectMapper JSON = new ObjectMapper();

    @TestConfiguration(proxyBeanMethods = false)
    static class Aislamiento {
        // El datasource no depende de variables locales, perfiles MySQL ni Hikari.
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
    @Autowired UsuarioRepository usuarios;
    @Autowired JwtService jwt;
    @Autowired PasswordEncoder encoder;
    @Autowired DataSource dataSource;
    @Autowired Environment environment;
    @MockitoBean AdminSeeder adminSeeder;
    @MockitoBean NotificacionService notificaciones;
    private Usuario propio;
    private Usuario ajeno;

    @BeforeEach
    void preparar() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertTrue(connection.getMetaData().getURL().startsWith("jdbc:h2:mem:mi-perfil"));
        }
        assertEquals("create-drop", environment.getProperty("spring.jpa.hibernate.ddl-auto"));
        assertEquals("false", environment.getProperty("spring.mail.host"));
        assertEquals("false", environment.getProperty("app.mensajeria.habilitada"));
        propio = crear(Rol.COMERCIO);
        ajeno = crear(Rol.REPARTIDOR);
    }

    private Usuario crear(Rol rol) {
        return usuarios.saveAndFlush(Usuario.builder().email(UUID.randomUUID()+"@perfil.invalid")
                .nombre("Ana").apellido("Prueba").telefono("+54 11 5555-1234")
                .DNI(UUID.randomUUID().toString()).password(encoder.encode("SoloPruebaFicticia123!"))
                .rol(rol).estado(EstadoUsuario.VALIDADO).tema(TemaInterfaz.OSCURO).build());
    }
    private String token() { return "Bearer " + jwt.generateToken(propio); }
    private void rechazar(Object cuerpo) throws Exception {
        String anterior = usuarios.findById(propio.getId()).orElseThrow().getNombre();
        mvc.perform(patch("/usuarios/me").header("Authorization",token())
                .contentType("application/json").content(JSON.writeValueAsString(cuerpo)))
                .andExpect(status().isBadRequest());
        assertEquals(anterior, usuarios.findById(propio.getId()).orElseThrow().getNombre());
    }

    @ParameterizedTest @EnumSource(Rol.class)
    void consultaYActualizacionPersistidaParaLosCuatroRoles(Rol rol) throws Exception {
        propio.setRol(rol); usuarios.saveAndFlush(propio);
        long cantidad = usuarios.count();
        var fechaAnterior = usuarios.findById(propio.getId()).orElseThrow().getFechaCreacion();
        mvc.perform(get("/usuarios/me").header("Authorization", token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(propio.getId()))
                .andExpect(jsonPath("$.dni").value(propio.getDNI()))
                .andExpect(jsonPath("$.rol").value(rol.name()))
                .andExpect(jsonPath("$.password").doesNotExist());
        mvc.perform(patch("/usuarios/me").header("Authorization",token()).contentType("application/json")
                .content("{\"nombre\":\"  María José  \",\"apellido\":\"O'Connor\",\"telefono\":\"+54 (11) 5555-9876\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("María José"))
                .andExpect(jsonPath("$.apellido").value("O'Connor"))
                .andExpect(jsonPath("$.tema").value("OSCURO"))
                .andExpect(jsonPath("$.password").doesNotExist());
        Usuario guardado = usuarios.findById(propio.getId()).orElseThrow();
        assertEquals("María José",guardado.getNombre());
        assertEquals("O'Connor",guardado.getApellido());
        assertEquals("+54 (11) 5555-9876",guardado.getTelefono());
        assertEquals(propio.getEmail(),guardado.getEmail());
        assertEquals(propio.getDNI(),guardado.getDNI());
        assertEquals(rol,guardado.getRol());
        assertEquals(EstadoUsuario.VALIDADO,guardado.getEstado());
        assertTrue(propio.getPassword().equals(guardado.getPassword()),"La contraseña debe conservarse");
        assertEquals(fechaAnterior,guardado.getFechaCreacion());
        assertEquals("Ana",usuarios.findById(ajeno.getId()).orElseThrow().getNombre());
        assertEquals(cantidad,usuarios.count());
        mvc.perform(get("/usuarios/me").header("Authorization",token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("María José"));
        verifyNoInteractions(notificaciones);
    }

    @ParameterizedTest
    @ValueSource(strings={"id","usuarioId","email","dni","DNI","password","rol","estado","tema","vehiculo","otro","NOMBRE"})
    void rechazaCamposAjenosSinAplicarCambiosParciales(String campo) throws Exception {
        rechazar(Map.of("nombre","Cambio",campo,"valor-no-permitido"));
    }

    static Stream<Arguments> invalidos() {
        return Stream.of(Arguments.of("nombre",""),Arguments.of("nombre","   "),
                Arguments.of("nombre","<img src=x>"),Arguments.of("nombre","Ana123"),
                Arguments.of("nombre","a".repeat(101)),Arguments.of("apellido","\n"),
                Arguments.of("apellido","Prueba<script>"),Arguments.of("apellido","a".repeat(101)),
                Arguments.of("telefono","123456"),Arguments.of("telefono","1234567890123456"),
                Arguments.of("telefono","abc55551234"),Arguments.of("telefono","11+55551234"),
                Arguments.of("telefono","1"+" ".repeat(24)+"234567"));
    }
    @ParameterizedTest @MethodSource("invalidos")
    void validaCamposAntesDePersistir(String campo,String valor) throws Exception {
        Map<String,Object> cuerpo = new HashMap<>();
        cuerpo.put("nombre","Cambio"); cuerpo.put(campo,valor); rechazar(cuerpo);
    }

    @ParameterizedTest @ValueSource(strings={"nombre","apellido","telefono","id"})
    void rechazaNullExplicito(String campo) throws Exception {
        Map<String,Object> cuerpo = new HashMap<>(); cuerpo.put(campo,null); rechazar(cuerpo);
    }

    @Test void patchParcialConservaCamposNoEnviadosInclusoTelefonoLegacy() throws Exception {
        propio.setTelefono("000"); usuarios.saveAndFlush(propio);
        mvc.perform(patch("/usuarios/me").header("Authorization",token()).contentType("application/json")
                .content("{\"nombre\":\"Álex\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.telefono").value("000"))
                .andExpect(jsonPath("$.apellido").value("Prueba"));
    }
    @Test void aparienciaConservaSuEndpointYNoDeshaceLosDatosPersonales() throws Exception {
        mvc.perform(patch("/usuarios/me").header("Authorization",token()).contentType("application/json")
                .content("{\"nombre\":\"Álex\"}"))
                .andExpect(status().isOk());
        mvc.perform(patch("/usuarios/me/tema").header("Authorization",token()).contentType("application/json")
                .content("{\"tema\":\"CLARO\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tema").value("CLARO"))
                .andExpect(jsonPath("$.nombre").value("Álex"));
        assertEquals("Álex",usuarios.findById(propio.getId()).orElseThrow().getNombre());
    }
    @Test void rechazaBodyVacioYJsonMalformado() throws Exception {
        rechazar(Map.of());
        mvc.perform(patch("/usuarios/me").header("Authorization",token()).contentType("application/json").content("{"))
                .andExpect(status().isBadRequest());
    }
    @Test void sinAutenticacionNiTokenValidoNoConsultaNiActualiza() throws Exception {
        mvc.perform(get("/usuarios/me")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/usuarios/me").contentType("application/json").content("{\"nombre\":\"Cambio\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/usuarios/me").header("Authorization","Bearer invalido"))
                .andExpect(status().isUnauthorized());
        assertEquals("Ana",usuarios.findById(propio.getId()).orElseThrow().getNombre());
    }
    @Test void noPermiteUsarLaRutaAdministrativaParaEditarOtroUsuario() throws Exception {
        mvc.perform(patch("/usuarios/admin/"+ajeno.getId()).header("Authorization",token())
                .contentType("application/json").content("{\"nombre\":\"Cambio\"}"))
                .andExpect(status().isForbidden());
        assertEquals("Ana",usuarios.findById(ajeno.getId()).orElseThrow().getNombre());
    }
    @ParameterizedTest @EnumSource(value=EstadoUsuario.class,names={"EN_EVALUACION","RECHAZADO","BLOQUEADO"})
    void cuentasNoValidadasNoPuedenActualizar(EstadoUsuario estado) throws Exception {
        propio.setEstado(estado); usuarios.saveAndFlush(propio);
        mvc.perform(patch("/usuarios/me").header("Authorization",token())
                .contentType("application/json").content("{\"nombre\":\"Cambio\"}"))
                .andExpect(status().isUnauthorized());
        assertEquals("Ana",usuarios.findById(propio.getId()).orElseThrow().getNombre());
    }
}
