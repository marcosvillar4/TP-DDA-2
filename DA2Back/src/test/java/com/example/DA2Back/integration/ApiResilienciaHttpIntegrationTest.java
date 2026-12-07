package com.example.DA2Back.integration;

import com.example.DA2Back.Seguridad.dato.EstadoUsuario;
import com.example.DA2Back.Seguridad.dato.Rol;
import com.example.DA2Back.Seguridad.dato.Usuario;
import com.example.DA2Back.Seguridad.dato.UsuarioRepository;
import com.example.DA2Back.Seguridad.negocio.JwtService;
import com.example.DA2Back.comercio.dato.Comercio;
import com.example.DA2Back.comercio.dato.ComercioRepository;
import com.example.DA2Back.deposito.dato.Deposito;
import com.example.DA2Back.deposito.dato.DepositoRepository;
import com.example.DA2Back.pedidos.dato.EstadoPedido;
import com.example.DA2Back.pedidos.dato.PedidosRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Eje C (criterios que la catedra ejecuta en vivo), sobre el contexto Spring completo con H2:
 *  - POST /api/pedidos con Idempotency-Key: un unico recurso, misma respuesta.
 *  - ETag + If-Match: actualizacion con ETag desactualizado -> 412 sin modificar nada.
 *  - Errores en formato Problem Details (RFC 9457), application/problem+json.
 * La version contra MySQL real y con requests concurrentes esta en resiliencia/ApiMySqlResilienciaIT.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiResilienciaHttpIntegrationTest {

    private static final String PROBLEM_JSON = "application/problem+json";

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private ComercioRepository comercios;
    @Autowired private DepositoRepository depositos;
    @Autowired private PedidosRepository pedidos;

    private Long comercioId;
    private Long depositoId;
    private String tokenAdmin;
    private String tokenComercio;

    @BeforeEach
    void preparar() {
        String sufijo = UUID.randomUUID().toString().substring(0, 8);
        tokenAdmin = jwtService.generateToken(crearUsuario("admin." + sufijo + "@resiliencia.test", "7" + sufijo, Rol.ADMIN));
        Usuario duenoComercio = crearUsuario("comercio." + sufijo + "@resiliencia.test", "8" + sufijo, Rol.COMERCIO);
        tokenComercio = jwtService.generateToken(duenoComercio);

        Comercio comercio = comercios.save(Comercio.builder()
                .usuarioId(duenoComercio.getId())
                .nombreComercial("Comercio " + sufijo).razonSocial("RS " + sufijo)
                .direccion("Av. Siempreviva 123").CUIT("CUIT-" + sufijo)
                .telefono("1122334455").email(duenoComercio.getEmail()).build());
        Deposito deposito = new Deposito();
        deposito.setNombre("Deposito " + sufijo);
        deposito.setDireccion("Av. Deposito 100");
        deposito.setComercio(comercio);
        deposito.setUsuarioId(System.nanoTime());
        comercioId = comercio.getId();
        depositoId = depositos.save(deposito).getId();
    }

    // ------------------------------------------------------------------ Idempotency-Key

    @Test
    @DisplayName("Sin Idempotency-Key cada POST crea un pedido distinto (comportamiento previo intacto)")
    void sinClaveCreaDosPedidos() throws Exception {
        long antes = pedidos.count();

        mockMvc.perform(crear(tokenAdmin, null, "Destino 1")).andExpect(status().isCreated());
        mockMvc.perform(crear(tokenAdmin, null, "Destino 1")).andExpect(status().isCreated());

        assertEquals(antes + 2, pedidos.count());
    }

    @Test
    @DisplayName("POST repetido con la misma Idempotency-Key: un unico pedido y la misma respuesta")
    void mismaClaveMismoRecurso() throws Exception {
        String clave = UUID.randomUUID().toString();
        long antes = pedidos.count();

        MvcResult primera = mockMvc.perform(crear(tokenAdmin, clave, "Destino A"))
                .andExpect(status().isCreated())
                .andExpect(header().exists("ETag"))
                .andExpect(header().exists("Location"))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andReturn();
        MvcResult segunda = mockMvc.perform(crear(tokenAdmin, clave, "Destino A"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn();

        assertEquals(idDe(primera), idDe(segunda));
        assertEquals(primera.getResponse().getContentAsString(), segunda.getResponse().getContentAsString(),
                "la repeticion devuelve exactamente la misma respuesta");
        assertEquals(primera.getResponse().getHeader("ETag"), segunda.getResponse().getHeader("ETag"));
        assertEquals(primera.getResponse().getHeader("Location"), segunda.getResponse().getHeader("Location"));
        assertEquals(antes + 1, pedidos.count(), "solo se creo un pedido");
    }

    @Test
    @DisplayName("Misma clave con otro cuerpo -> 422 Problem Details; no se crea ningun pedido nuevo")
    void claveReutilizadaConOtroCuerpo() throws Exception {
        String clave = UUID.randomUUID().toString();
        mockMvc.perform(crear(tokenAdmin, clave, "Destino A")).andExpect(status().isCreated());
        long antes = pedidos.count();

        mockMvc.perform(crear(tokenAdmin, clave, "Destino DISTINTO"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:logired:problem:idempotency-key-reuse"))
                .andExpect(jsonPath("$.status").value(422));

        assertEquals(antes, pedidos.count());
    }

    @Test
    @DisplayName("La clave es por usuario: otro usuario con la misma clave crea su propio pedido")
    void claveAisladaPorUsuario() throws Exception {
        String clave = UUID.randomUUID().toString();

        MvcResult delAdmin = mockMvc.perform(crear(tokenAdmin, clave, "Destino A"))
                .andExpect(status().isCreated()).andReturn();
        MvcResult delComercio = mockMvc.perform(crear(tokenComercio, clave, "Destino A"))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andReturn();

        assertNotEquals(idDe(delAdmin), idDe(delComercio));
    }

    @Test
    @DisplayName("Si la creacion falla la clave queda libre: se puede reintentar con la misma clave")
    void falloLiberaLaClave() throws Exception {
        String clave = UUID.randomUUID().toString();
        long antes = pedidos.count();

        // Deposito inexistente: la operacion falla y se hace rollback (tambien del registro de la clave).
        MockHttpServletRequestBuilder invalida = post("/api/pedidos")
                .header("Authorization", "Bearer " + tokenAdmin)
                .header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comercioId\":" + comercioId + ",\"depositoId\":999999999,\"direccionDestino\":\"X\"}");
        MvcResult fallo = mockMvc.perform(invalida).andReturn();
        assertTrue(fallo.getResponse().getStatus() >= 400, "la creacion invalida debe fallar");
        assertEquals(antes, pedidos.count());

        mockMvc.perform(crear(tokenAdmin, clave, "Destino valido"))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
        assertEquals(antes + 1, pedidos.count());
    }

    @Test
    @DisplayName("Idempotency-Key con espacios o demasiado larga -> 400 Problem Details")
    void claveInvalida400() throws Exception {
        mockMvc.perform(crear(tokenAdmin, "con espacios", "Destino"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
        mockMvc.perform(crear(tokenAdmin, "k".repeat(256), "Destino"))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ ETag / If-Match

    @Test
    @DisplayName("GET devuelve ETag; If-Match con el ETag vigente aplica la transicion y entrega un ETag nuevo")
    void ifMatchVigente() throws Exception {
        long id = crearPedidoId();
        String etag = etagDe(id);

        MvcResult r = mockMvc.perform(patch("/api/pedidos/" + id + "/listo-para-retirar")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .header("If-Match", etag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("LISTO_PARA_RETIRAR"))
                .andReturn();

        String nuevo = r.getResponse().getHeader("ETag");
        assertNotNull(nuevo);
        assertNotEquals(etag, nuevo);
        assertEquals(nuevo, etagDe(id), "el ETag de la respuesta es el que devuelve un GET posterior");
    }

    @Test
    @DisplayName("If-Match desactualizado -> 412 Problem Details y el pedido no cambia")
    void ifMatchDesactualizado412() throws Exception {
        long id = crearPedidoId();
        String etagViejo = etagDe(id);
        mockMvc.perform(patch("/api/pedidos/" + id + "/listo-para-retirar")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk());

        // Otro cliente todavia tiene el ETag anterior e intenta cancelar con esa version.
        mockMvc.perform(delete("/api/pedidos/" + id + "/cancelar")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .header("If-Match", etagViejo))
                .andExpect(status().isPreconditionFailed())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:logired:problem:precondition-failed"))
                .andExpect(jsonPath("$.title").value("Precondition Failed"))
                .andExpect(jsonPath("$.status").value(412))
                .andExpect(jsonPath("$.instance").value("/api/pedidos/" + id + "/cancelar"));

        assertEquals(EstadoPedido.LISTO_PARA_RETIRAR, pedidos.findById(id).orElseThrow().getEstado(),
                "con 412 no se modifica nada");
    }

    @Test
    @DisplayName("If-Match: * y la ausencia de If-Match no exigen version (compatibilidad)")
    void ifMatchComodinYSinCabecera() throws Exception {
        long a = crearPedidoId();
        long b = crearPedidoId();

        mockMvc.perform(patch("/api/pedidos/" + a + "/listo-para-retirar")
                        .header("Authorization", "Bearer " + tokenAdmin).header("If-Match", "*"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/pedidos/" + b + "/listo-para-retirar")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("El 412 tiene prioridad sobre el 409: una version vieja no llega a evaluar la transicion")
    void precondicionAntesQueTransicion() throws Exception {
        long id = crearPedidoId();
        String etagViejo = etagDe(id);
        mockMvc.perform(patch("/api/pedidos/" + id + "/listo-para-retirar")
                .header("Authorization", "Bearer " + tokenAdmin)).andExpect(status().isOk());

        // Repetir la misma transicion con la version vieja: 412 (no 409 por transicion invalida).
        mockMvc.perform(patch("/api/pedidos/" + id + "/listo-para-retirar")
                        .header("Authorization", "Bearer " + tokenAdmin).header("If-Match", etagViejo))
                .andExpect(status().isPreconditionFailed());
        // Sin precondicion, la misma request si es una transicion invalida: 409.
        mockMvc.perform(patch("/api/pedidos/" + id + "/listo-para-retirar")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ Problem Details

    @Test
    @DisplayName("404 de negocio en Problem Details con instance y campos de compatibilidad")
    void problem404() throws Exception {
        mockMvc.perform(get("/api/pedidos/987654321").header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.instance").value("/api/pedidos/987654321"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    @DisplayName("409 por transicion invalida del patron State en Problem Details")
    void problem409() throws Exception {
        long id = crearPedidoId();
        mockMvc.perform(patch("/api/pedidos/" + id + "/entregar")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"));
    }

    @Test
    @DisplayName("400 por JSON invalido en Problem Details, sin eco del contenido enviado")
    void problem400() throws Exception {
        mockMvc.perform(post("/api/pedidos")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{esto no es json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("401 sin token (filtro de seguridad) en Problem Details")
    void problem401() throws Exception {
        mockMvc.perform(get("/api/pedidos/1"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.instance").value("/api/pedidos/1"));
    }

    @Test
    @DisplayName("403 por rol insuficiente (regla de URL) en Problem Details")
    void problem403() throws Exception {
        mockMvc.perform(patch("/api/pedidos/1/retirar").header("Authorization", "Bearer " + tokenComercio))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.title").value("Forbidden"));
    }

    @Test
    @DisplayName("405 de Spring MVC en Problem Details con la cabecera Allow")
    void problem405() throws Exception {
        mockMvc.perform(put("/api/pedidos").header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().exists("Allow"))
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(405));
    }

    // ------------------------------------------------------------------ helpers

    private MockHttpServletRequestBuilder crear(String token, String clave, String destino) {
        MockHttpServletRequestBuilder req = post("/api/pedidos")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comercioId\":" + comercioId + ",\"depositoId\":" + depositoId
                        + ",\"direccionDestino\":\"" + destino + "\"}");
        if (clave != null) {
            req.header("Idempotency-Key", clave);
        }
        return req;
    }

    private long crearPedidoId() throws Exception {
        return idDe(mockMvc.perform(crear(tokenAdmin, null, "Destino " + UUID.randomUUID()))
                .andExpect(status().isCreated()).andReturn());
    }

    private String etagDe(long id) throws Exception {
        MvcResult r = mockMvc.perform(get("/api/pedidos/" + id).header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andReturn();
        return r.getResponse().getHeader("ETag");
    }

    private static long idDe(MvcResult r) throws Exception {
        return ((Number) JsonPath.read(r.getResponse().getContentAsString(), "$.id")).longValue();
    }

    private Usuario crearUsuario(String email, String dni, Rol rol) {
        return usuarios.save(Usuario.builder()
                .email(email).password("encoded-pass").nombre("Test").apellido(rol.name())
                .DNI(dni).telefono("1100000000").rol(rol).estado(EstadoUsuario.VALIDADO).build());
    }
}
