package com.example.DA2Back.idempotencia.dato;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface RegistroIdempotenciaRepository extends JpaRepository<RegistroIdempotencia, Long> {

    Optional<RegistroIdempotencia> findByUsuarioIdAndClave(Long usuarioId, String clave);

    long deleteByCreadoEnBefore(Instant limite);
}
