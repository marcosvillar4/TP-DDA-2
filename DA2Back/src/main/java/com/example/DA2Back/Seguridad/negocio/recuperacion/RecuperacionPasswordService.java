package com.example.DA2Back.Seguridad.negocio.recuperacion;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.DA2Back.Seguridad.dato.UsuarioRepository;
import com.example.DA2Back.Seguridad.excepcion.CambioPasswordInvalidoException;
import com.example.DA2Back.Seguridad.excepcion.RecursoNoEncontradoException;
import com.example.DA2Back.Seguridad.negocio.IUsuarioService;

/**
 * "Olvidaste tu contraseña". Orquesta el flujo y delega lo propio de cada canal en un
 * {@link MetodoRecuperacion}; los métodos disponibles se descubren solos.
 *
 *  - solicitar():   busca la cuenta y, si está activa, deja que el método inicie el desafío.
 *                   Se comporta igual exista o no la cuenta (no revela qué correos están registrados).
 *  - restablecer(): el método valida y consume la prueba; luego se cambia la contraseña con la misma
 *                   lógica del cambio normal, que además revoca todas las sesiones.
 */
@Service
public class RecuperacionPasswordService {

    public static final String METODO_POR_DEFECTO = RecuperacionPorEmail.METODO_ID;

    private static final Logger log = LoggerFactory.getLogger(RecuperacionPasswordService.class);

    private final UsuarioRepository usuarios;
    private final IUsuarioService usuarioService;
    private final Map<String, MetodoRecuperacion> metodos;

    public RecuperacionPasswordService(UsuarioRepository usuarios, IUsuarioService usuarioService,
                                       List<MetodoRecuperacion> metodos) {
        this.usuarios = usuarios;
        this.usuarioService = usuarioService;
        Map<String, MetodoRecuperacion> porId = new LinkedHashMap<>();
        for (MetodoRecuperacion metodo : metodos) {
            if (porId.put(normalizar(metodo.id()), metodo) != null) {
                throw new IllegalStateException("Método de recuperación duplicado: " + metodo.id());
            }
        }
        this.metodos = Collections.unmodifiableMap(porId);
    }

    /** Ids de los métodos que el backend soporta (para que el frontend pueda ofrecerlos). */
    public Set<String> metodosDisponibles() {
        return metodos.keySet();
    }

    @Transactional
    public void solicitar(String metodoId, String email) {
        MetodoRecuperacion metodo = resolver(metodoId);
        if (email == null || email.isBlank()) {
            return;
        }
        usuarios.findByEmail(email.trim())
                .filter(u -> u.isEnabled() && u.isAccountNonLocked() && metodo.aplicaA(u))
                .ifPresentOrElse(metodo::iniciar,
                        () -> log.info("Recuperación de contraseña solicitada para una cuenta inexistente o no elegible"));
    }

    @Transactional
    public void restablecer(String metodoId, PruebaRecuperacion prueba, String passwordNueva, String confirmacion) {
        MetodoRecuperacion metodo = resolver(metodoId);
        if (passwordNueva == null || !passwordNueva.equals(confirmacion)) {
            throw new CambioPasswordInvalidoException("PASSWORD_CONFIRMACION_DISTINTA", "La confirmación no coincide");
        }
        Long usuarioId = metodo.verificar(prueba)
                .orElseThrow(CambioPasswordInvalidoException::enlaceInvalido);
        try {
            // Si falla (cuenta bloqueada, contraseña inválida), la transacción revierte y la prueba no se gasta.
            usuarioService.restablecerPassword(usuarioId, passwordNueva);
        } catch (RecursoNoEncontradoException ex) {
            throw CambioPasswordInvalidoException.enlaceInvalido();
        }
    }

    private MetodoRecuperacion resolver(String metodoId) {
        String id = (metodoId == null || metodoId.isBlank()) ? METODO_POR_DEFECTO : metodoId;
        MetodoRecuperacion metodo = metodos.get(normalizar(id));
        if (metodo == null) {
            throw new CambioPasswordInvalidoException("METODO_NO_SOPORTADO",
                    "El método de recuperación no está disponible");
        }
        return metodo;
    }

    private static String normalizar(String id) {
        return id.trim().toUpperCase(Locale.ROOT);
    }
}