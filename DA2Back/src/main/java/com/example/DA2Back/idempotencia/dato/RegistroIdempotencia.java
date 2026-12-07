package com.example.DA2Back.idempotencia.dato;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Registro de una Idempotency-Key ya consumida. La unicidad (usuario, clave) la garantiza la base:
 * dos requests con la misma clave no pueden crear dos recursos aunque lleguen a la vez.
 *
 * Se inserta en la MISMA transaccion que la operacion protegida: o existen el recurso y su registro,
 * o no existe ninguno de los dos (no hay estado "en proceso" que pueda quedar colgado).
 */
@Entity
@Table(name = "idempotency_keys",
        uniqueConstraints = @UniqueConstraint(name = "uk_idempotency_usuario_clave",
                columnNames = {"usuario_id", "clave"}))
@Getter
@Setter
@NoArgsConstructor
public class RegistroIdempotencia {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "usuario_id", nullable = false)
    private Long usuarioId;

    @Column(name = "clave", nullable = false, length = 255)
    private String clave;

    /** SHA-256 (hex) del contenido de la solicitud original: detecta la reutilizacion de la clave con otro cuerpo. */
    @Column(name = "huella", nullable = false, length = 64)
    private String huella;

    /** Identificador del recurso creado (p. ej. el id del pedido). */
    @Column(name = "referencia", length = 255)
    private String referencia;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    public RegistroIdempotencia(Long usuarioId, String clave, String huella) {
        this.usuarioId = usuarioId;
        this.clave = clave;
        this.huella = huella;
        this.creadoEn = Instant.now();
    }
}
