package com.example.DA2Back.Seguridad.negocio;

import com.example.DA2Back.Seguridad.dato.*;
import com.example.DA2Back.Seguridad.excepcion.RecursoNoEncontradoException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Orden unico: usuario primero, refresh despues. Locks conservados hasta commit/rollback.
 * refresh() evita usar entidades viejas del primer nivel (incluido el principal de OSIV).
 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY, noRollbackFor = {
        RecursoNoEncontradoException.class,
        com.example.DA2Back.Seguridad.excepcion.RefreshTokenInvalidoException.class})
public class BloqueoCredencialesService {
    private final UsuarioRepository usuarios;
    private final RefreshTokenRepository tokens;
    @PersistenceContext private EntityManager em;

    public Usuario porId(Long id) {
        Usuario usuario = usuarios.findByIdForUpdate(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario no encontrado"));
        em.refresh(usuario, LockModeType.PESSIMISTIC_WRITE);
        return usuario;
    }

    public Usuario porEmail(String email) {
        Usuario usuario = usuarios.findByEmailForUpdate(email)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario no encontrado"));
        em.refresh(usuario, LockModeType.PESSIMISTIC_WRITE);
        return usuario;
    }

    public RefreshToken token(String hash) {
        RefreshToken token = tokens.findByTokenHashForUpdate(hash)
                .orElseThrow(() -> new com.example.DA2Back.Seguridad.excepcion.RefreshTokenInvalidoException(
                        "Refresh token inválido, revocado o vencido"));
        em.refresh(token, LockModeType.PESSIMISTIC_WRITE);
        return token;
    }
}
