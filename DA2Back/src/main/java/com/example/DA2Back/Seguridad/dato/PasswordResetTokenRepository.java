package com.example.DA2Back.Seguridad.dato;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    /** Hay un enlace pedido hace poco: sirve para no mandar correos en ráfaga. */
    @Query("select count(t) > 0 from PasswordResetToken t where t.usuarioId = :usuarioId and t.creadoEn > :desde")
    boolean existeCreadoDesde(@Param("usuarioId") Long usuarioId, @Param("desde") Instant desde);

    @Query("select t.usuarioId from PasswordResetToken t where t.tokenHash = :hash and t.expiraEn > :ahora")
    Optional<Long> findUsuarioIdVigente(@Param("hash") String hash, @Param("ahora") Instant ahora);

    /** Un enlace nuevo invalida el anterior. */
    @Modifying
    @Query("delete from PasswordResetToken t where t.usuarioId = :usuarioId")
    int eliminarDelUsuario(@Param("usuarioId") Long usuarioId);

    /** Uso único y atómico: con dos pedidos simultáneos, solo uno recibe 1. */
    @Modifying
    @Query("delete from PasswordResetToken t where t.tokenHash = :hash and t.expiraEn > :ahora")
    int consumir(@Param("hash") String hash, @Param("ahora") Instant ahora);
}