package com.example.DA2Back.Seguridad.negocio;

import lombok.RequiredArgsConstructor;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import org.springframework.stereotype.Service;

import com.example.DA2Back.Seguridad.dato.Usuario;
import com.example.DA2Back.Seguridad.dto.LoginDTO;
import com.example.DA2Back.Seguridad.dto.LoginResponseDTO;
import com.example.DA2Back.Seguridad.dto.RegisterDTO;
import com.example.DA2Back.Seguridad.dto.UsuarioResponseDTO;
import com.example.DA2Back.Seguridad.excepcion.CredencialesInvalidasException;
import com.example.DA2Back.Seguridad.excepcion.DemasiadosIntentosException;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements IAuthService {

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final IUsuarioService usuarioService;
    private final ControlIntentosLoginService controlIntentosLoginService;
    private final RefreshTokenService refreshTokenService;

    @Override
    public UsuarioResponseDTO registrar(RegisterDTO dto) {
        return usuarioService.registrar(dto);
    }

    public LoginResponseDTO login(LoginDTO loginDTO) {

        String email = loginDTO.getEmail();
        Authentication authentication;

        try {
            authentication = authenticationManager.authenticate(
                            new UsernamePasswordAuthenticationToken(
                                    email,
                                    loginDTO.getPassword()
                            )
                    );

        } catch (BadCredentialsException ex) {
            // Contraseña incorrecta: cuenta como intento fallido.
            boolean recienBloqueado = controlIntentosLoginService.registrarIntentoFallido(email);
            if (recienBloqueado) {
                throw new DemasiadosIntentosException(
                        "La cuenta está bloqueada por intentos fallidos consecutivos",
                        controlIntentosLoginService.getRetryAfterSeconds());
            }
            throw new CredencialesInvalidasException("Email o contraseña incorrectos");

        } catch (LockedException ex) {
            // Cuenta ya bloqueada (estado BLOQUEADO): no suma intento nuevo.
            throw new CredencialesInvalidasException("La cuenta está bloqueada y no se puede iniciar sesión");

        } catch (DisabledException ex) {
            // Cuenta aun no validada (estado != VALIDADO): no suma intento nuevo.
            throw new CredencialesInvalidasException("La cuenta aún no fue validada");
        }

        Usuario usuario = (Usuario) authentication.getPrincipal();
        // La revalidacion concurrente queda fuera del catch de contraseña incorrecta.
        // CredencialesModificadasException produce 401 sin incrementar ni reiniciar SEC-W01.
        var sesion = refreshTokenService.emitirParaLogin(usuario.getId(), usuario.getPassword());
        controlIntentosLoginService.registrarLoginExitoso(email);
        return construirRespuesta(sesion.usuario(), sesion.nuevoRefreshToken());
    }

    /**
     * SEC-W03: rota el refresh token. Si fue revocado por logout (o ya se
     * usó), RefreshTokenService lanza RefreshTokenInvalidoException → 401.
     */
    @Override
    public LoginResponseDTO refrescar(String refreshToken) {
        RefreshTokenService.Rotacion rotacion = refreshTokenService.rotar(refreshToken);
        return construirRespuesta(rotacion.usuario(), rotacion.nuevoRefreshToken());
    }

    /** SEC-W03: logout del lado servidor; el refresh token queda revocado. */
    @Override
    public void logout(String refreshToken) {
        refreshTokenService.revocar(refreshToken);
    }

    private LoginResponseDTO construirRespuesta(Usuario usuario, String refreshToken) {
        return new LoginResponseDTO(
                jwtService.generateToken(usuario),
                refreshToken,
                usuario.getId(),
                usuario.getNombre(),
                usuario.getApellido(),
                usuario.getEmail(),
                usuario.getRol(),
                usuario.getTema()
        );
    }
}
