package com.example.DA2Back.resiliencia;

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
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Eje C sobre MySQL REAL con requests CONCURRENTES: lo que H2 + un solo hilo no puede demostrar.
 *
 *  - Idempotency-Key: N requests simultaneos con la misma clave crean UN solo pedido.
 *  - If-Match: dos actualizaciones simultaneas con el mismo ETag -> una gana (200) y la otra recibe 412,
 *    porque la precondicion se evalua con el pedido bloqueado (SELECT ... FOR UPDATE).
 */
@EnabledIf("com.example.DA2Back.resiliencia.CondicionDocker#disponible")
class ApiMySqlResilienciaIT extends ResilienciaBaseIT {

    private static final int CONCURRENTES = 6;

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private ComercioRepository comercios;
    @Autowired private DepositoRepository depositos;
    @Autowired private PedidosRepository pedidos;

    private Long comercioId;
    private Long depositoId;
    private String token;

    @BeforeEach
    void preparar() {
        String sufijo = UUID.randomUUID().toString().substring(0, 8);
        Usuario admin = usuarios.save(Usuario.builder()
                .email("admin." + sufijo + "@mysql.test").password("encoded-pass")
                .nombre("Test").apellido("ADMIN").DNI("9" + sufijo).telefono("1100000000")
                .rol(Rol.ADMIN).estado(EstadoUsuario.VALIDADO).build());
        token = jwtService.generateToken(admin);

        Comercio comercio = comercios.save(Comercio.builder()
                .usuarioId(System.nanoTime())
                .nombreComercial("Comercio " + sufijo).razonSocial("RS " + sufijo)
                .direccion("Av. Siempreviva 123").CUIT("CUIT-" + sufijo)
                .telefono("1122334455").email(sufijo + "@mysql.test").build());
        Deposito deposito = new Deposito();
        deposito.setNombre("Deposito " + sufijo);
        deposito.setDireccion("Av. Deposito 100");
        deposito.setComercio(comercio);
        deposito.setUsuarioId(System.nanoTime());
        comercioId = comercio.getId();
        depositoId = depositos.save(deposito).getId();
    }

    @Test
    @DisplayName("Idempotency-Key con requests simultaneos (MySQL real): se crea un unico pedido")
    void mismaClaveConcurrenteCreaUnSoloPedido() throws Exception {
        String clave = UUID.randomUUID().toString();
        String cuerpo = "{\"comercioId\":" + comercioId + ",\"depositoId\":" + depositoId
                + ",\"direccionDestino\":\"Destino concurrente\"}";
        long antes = pedidos.count();

        List<MockHttpServletResponse> respuestas = enParalelo(CONCURRENTES, () -> mockMvc.perform(
                        post("/api/pedidos")
                                .header("Authorization", "Bearer " + token)
                                .header("Idempotency-Key", clave)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(cuerpo))
                .andReturn().getResponse());

        // Cada request termina en 201 (original o repeticion) o, si la base abortó a un perdedor por
        // deadlock/timeout de lock, en 409 reintentable. Nunca en 5xx y nunca con un segundo pedido.
        Set<Long> ids = new HashSet<>();
        int originales = 0;
        for (MockHttpServletResponse r : respuestas) {
            assertTrue(r.getStatus() == 201 || r.getStatus() == 409,
                    "estado inesperado " + r.getStatus() + ": " + r.getContentAsString());
            if (r.getStatus() == 201) {
                ids.add(((Number) JsonPath.read(r.getContentAsString(), "$.id")).longValue());
                if (r.getHeader("Idempotent-Replayed") == null) {
                    originales++;
                }
            }
        }
        assertFalse(ids.isEmpty(), "al menos un request debe haber creado el pedido");
        assertEquals(1, ids.size(), "todos los 201 apuntan al mismo pedido");
        assertEquals(1, originales, "solo un request ejecuto la creacion; el resto fue repeticion");
        assertEquals(antes + 1, pedidos.count(), "un unico pedido persistido");
    }

    @Test
    @DisplayName("Dos actualizaciones simultaneas con el mismo ETag (MySQL real): una gana y la otra recibe 412")
    void ifMatchConcurrenteSoloUnoGana() throws Exception {
        MockHttpServletResponse creado = mockMvc.perform(post("/api/pedidos")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comercioId\":" + comercioId + ",\"depositoId\":" + depositoId
                                + ",\"direccionDestino\":\"Destino ETag\"}"))
                .andReturn().getResponse();
        assertEquals(201, creado.getStatus());
        long id = ((Number) JsonPath.read(creado.getContentAsString(), "$.id")).longValue();
        String etag = mockMvc.perform(get("/api/pedidos/" + id).header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getHeader("ETag");
        assertNotNull(etag);

        // Dos clientes leyeron la misma version y ambos cancelan con ella.
        List<MockHttpServletResponse> respuestas = enParalelo(2, () -> mockMvc.perform(
                        delete("/api/pedidos/" + id + "/cancelar")
                                .header("Authorization", "Bearer " + token)
                                .header("If-Match", etag))
                .andReturn().getResponse());

        List<Integer> estados = new ArrayList<>();
        respuestas.forEach(r -> estados.add(r.getStatus()));
        estados.sort(Integer::compareTo);
        assertEquals(List.of(200, 412), estados,
                "exactamente una actualizacion se aplica; la otra, con ETag desactualizado, recibe 412");
        assertEquals(EstadoPedido.CANCELADO, pedidos.findById(id).orElseThrow().getEstado());
    }

    // ------------------------------------------------------------------ helpers

    /** Lanza la misma tarea en {@code hilos} hilos a la vez (compuerta de arranque comun). */
    private static <T> List<T> enParalelo(int hilos, Callable<T> tarea) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        try {
            CountDownLatch listos = new CountDownLatch(hilos);
            CountDownLatch largada = new CountDownLatch(1);
            List<Future<T>> futuros = new ArrayList<>();
            for (int i = 0; i < hilos; i++) {
                futuros.add(pool.submit(() -> {
                    listos.countDown();
                    largada.await();
                    return tarea.call();
                }));
            }
            assertTrue(listos.await(30, TimeUnit.SECONDS));
            largada.countDown();
            List<T> resultados = new ArrayList<>();
            for (Future<T> futuro : futuros) {
                resultados.add(futuro.get(120, TimeUnit.SECONDS));
            }
            return resultados;
        } finally {
            pool.shutdownNow();
        }
    }
}
