package com.example.DA2Back.idempotencia.negocio;

import com.example.DA2Back.idempotencia.dato.RegistroIdempotencia;
import com.example.DA2Back.idempotencia.dato.RegistroIdempotenciaRepository;
import com.example.DA2Back.idempotencia.excepcion.ClaveIdempotenciaReutilizadaException;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Idempotencia de operaciones de creacion (cabecera Idempotency-Key).
 *
 * Garantia: para un mismo (usuario, clave) la operacion se ejecuta como maximo UNA vez, tambien con
 * requests simultaneos. El registro de la clave y la operacion comparten una unica transaccion:
 *
 *   - el INSERT del registro choca con el indice unico si la clave ya fue usada; si el otro request
 *     todavia no hizo commit, la base hace esperar a este hasta que termine;
 *   - si la operacion falla, el rollback deshace tambien el registro y la clave queda libre para reintentar;
 *   - si la clave ya existia con la misma huella, no se ejecuta nada y se devuelve la referencia del
 *     recurso original (el llamador responde con el mismo recurso);
 *   - si existia con otra huella: ClaveIdempotenciaReutilizadaException (422).
 */
@Service
public class ServicioIdempotencia {

    private static final Logger log = LoggerFactory.getLogger(ServicioIdempotencia.class);

    /** ASCII imprimible sin espacios, hasta 255 caracteres (UUID, ULID, etc.). */
    private static final Pattern CLAVE_VALIDA = Pattern.compile("[\\x21-\\x7E]{1,255}");

    private final RegistroIdempotenciaRepository registros;
    private final EntityManager entityManager;
    private final TransactionTemplate escritura;
    private final TransactionTemplate lectura;
    private final Duration ttl;

    public ServicioIdempotencia(RegistroIdempotenciaRepository registros,
                                EntityManager entityManager,
                                PlatformTransactionManager transactionManager,
                                @Value("${app.idempotencia.ttl-horas:24}") long ttlHoras) {
        this.registros = registros;
        this.entityManager = entityManager;
        // REQUIRES_NEW: la garantia no depende de que el llamador tenga (o no) una transaccion abierta.
        this.escritura = new TransactionTemplate(transactionManager);
        this.escritura.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.lectura = new TransactionTemplate(transactionManager);
        this.lectura.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.lectura.setReadOnly(true);
        this.ttl = Duration.ofHours(ttlHoras);
    }

    /**
     * Resultado de una ejecucion idempotente.
     *
     * @param valor      lo que devolvio la operacion; null si la solicitud era una repeticion
     * @param referencia identificador del recurso creado (el de la primera ejecucion si es repeticion)
     * @param repetido   true si la clave ya habia sido usada y la operacion NO se volvio a ejecutar
     */
    public record Resultado<T>(T valor, String referencia, boolean repetido) {
    }

    public <T> Resultado<T> ejecutar(String clave, Long usuarioId, String huella,
                                     Supplier<T> operacion, Function<T, String> referencia) {
        validarClave(clave);
        if (usuarioId == null) {
            throw new IllegalArgumentException("Idempotency-Key requiere un usuario autenticado");
        }
        try {
            Resultado<T> resultado = escritura.execute(status -> {
                RegistroIdempotencia registro =
                        registros.saveAndFlush(new RegistroIdempotencia(usuarioId, clave, huella));
                T valor = operacion.get();
                registro.setReferencia(referencia.apply(valor));
                registros.save(registro);
                return new Resultado<>(valor, registro.getReferencia(), false);
            });
            // Con Open-In-View la transaccion reutiliza el EntityManager del request: si quedara cacheada
            // la entidad recien creada, la primera respuesta saldria de memoria (p. ej. sin historial) y
            // las repeticiones de la base. Se limpia para que todas lean el mismo estado persistido.
            entityManager.clear();
            return resultado;
        } catch (DataIntegrityViolationException ex) {
            return repetir(clave, usuarioId, huella, ex);
        }
    }

    private <T> Resultado<T> repetir(String clave, Long usuarioId, String huella,
                                     DataIntegrityViolationException original) {
        RegistroIdempotencia existente = lectura.execute(
                status -> registros.findByUsuarioIdAndClave(usuarioId, clave).orElse(null));
        if (existente == null) {
            // La violacion de integridad no vino de la clave sino de la propia operacion.
            throw original;
        }
        if (!existente.getHuella().equals(huella)) {
            throw new ClaveIdempotenciaReutilizadaException(
                    "La Idempotency-Key ya se uso con una solicitud distinta; usá una clave nueva para una operación nueva");
        }
        log.info("[Idempotencia] Clave repetida: se devuelve el recurso {} sin ejecutar de nuevo", existente.getReferencia());
        return new Resultado<>(null, existente.getReferencia(), true);
    }

    /** SHA-256 hexadecimal de una representacion canonica de la solicitud. */
    public static String huella(String contenidoCanonico) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(contenidoCanonico.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }

    static void validarClave(String clave) {
        if (clave == null || !CLAVE_VALIDA.matcher(clave).matches()) {
            throw new IllegalArgumentException(
                    "Idempotency-Key inválida: debe tener entre 1 y 255 caracteres ASCII imprimibles, sin espacios");
        }
    }

    /** Las claves vencidas se descartan: pasado el TTL, repetir la clave crea un recurso nuevo. */
    @Scheduled(initialDelayString = "${app.idempotencia.purga-ms:3600000}",
            fixedDelayString = "${app.idempotencia.purga-ms:3600000}")
    @Transactional
    public void purgarVencidos() {
        long borrados = registros.deleteByCreadoEnBefore(Instant.now().minus(ttl));
        if (borrados > 0) {
            log.info("[Idempotencia] {} claves vencidas eliminadas", borrados);
        }
    }
}
