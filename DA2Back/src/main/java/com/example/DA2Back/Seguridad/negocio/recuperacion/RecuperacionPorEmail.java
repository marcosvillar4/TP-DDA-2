package com.example.DA2Back.Seguridad.negocio.recuperacion;

import java.time.Instant;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.example.DA2Back.Seguridad.dato.PasswordResetToken;
import com.example.DA2Back.Seguridad.dato.PasswordResetTokenRepository;
import com.example.DA2Back.Seguridad.dato.Usuario;
import com.example.DA2Back.Seguridad.negocio.RefreshTokenService;
import com.example.DA2Back.notificacion.negocio.NotificacionService;

import lombok.RequiredArgsConstructor;

/**
 * Recuperación por correo: envía un enlace con un token aleatorio de 256 bits.
 * En la base solo se guarda su hash SHA-256; es de un solo uso y un enlace nuevo invalida el anterior.
 */
@Component
@RequiredArgsConstructor
public class RecuperacionPorEmail implements MetodoRecuperacion {

    public static final String METODO_ID = "EMAIL";

    private final PasswordResetTokenRepository tokens;
    private final NotificacionService notificaciones;

    @Value("${app.password-reset.expiracion-minutos:30}")
    private long expiracionMinutos = 30;

    /** Mientras haya un enlace pedido hace menos de esto, no se manda otro (anti spam de correos). */
    @Value("${app.password-reset.espera-segundos:60}")
    private long esperaSegundos = 60;

    /** URL pública del frontend. Sale de la configuración, nunca del request (evita Host header poisoning). */
    @Value("${app.frontend-url:http://localhost:3000}")
    private String frontendUrl = "http://localhost:3000";

    @Override
    public String id() {
        return METODO_ID;
    }

    @Override
    @Transactional
    public void iniciar(Usuario usuario) {
        Instant ahora = Instant.now();
        if (tokens.existeCreadoDesde(usuario.getId(), ahora.minusSeconds(esperaSegundos))) {
            return;
        }
        tokens.eliminarDelUsuario(usuario.getId());

        String tokenPlano = RefreshTokenService.generarTokenAleatorio();
        tokens.save(PasswordResetToken.builder()
                .tokenHash(RefreshTokenService.hash(tokenPlano))
                .usuarioId(usuario.getId())
                .creadoEn(ahora)
                .expiraEn(ahora.plusSeconds(expiracionMinutos * 60))
                .build());

        // El token va en el fragmento (#): no llega al servidor web ni queda en logs ni en el Referer.
        notificaciones.notificarRecuperacionPassword(usuario, enlace(tokenPlano));
    }

    @Override
    @Transactional
    public Optional<Long> verificar(PruebaRecuperacion prueba) {
        if (prueba == null || prueba.secreto() == null || prueba.secreto().isBlank()) {
            return Optional.empty();
        }
        String hash = RefreshTokenService.hash(prueba.secreto().trim());
        Instant ahora = Instant.now();
        Optional<Long> usuarioId = tokens.findUsuarioIdVigente(hash, ahora);
        // Si dos pedidos llegan a la vez con el mismo enlace, solo uno consigue consumirlo.
        if (usuarioId.isPresent() && tokens.consumir(hash, ahora) == 1) {
            return usuarioId;
        }
        return Optional.empty();
    }

    private String enlace(String tokenPlano) {
        String base = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
        return base + "/reset-password#token=" + tokenPlano;
    }
}