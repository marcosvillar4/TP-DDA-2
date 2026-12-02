package com.example.DA2Back.Seguridad.negocio;

import com.example.DA2Back.Seguridad.dato.*;
import com.example.DA2Back.Seguridad.dto.LoginDTO;
import com.example.DA2Back.Seguridad.excepcion.CredencialesInvalidasException;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthServiceConcurrenciaTest {
    @Test void credencialVerificadaPeroObsoletaNoCuentaComoIntentoIncorrecto() {
        var manager=mock(AuthenticationManager.class);
        var bloqueos=mock(BloqueoCredencialesService.class);
        var repositorio=mock(RefreshTokenRepository.class);
        var intentos=mock(ControlIntentosLoginService.class);
        var autenticado=Usuario.builder().id(1L).email("cuenta@concurrencia.invalid")
                .rol(Rol.COMERCIO).estado(EstadoUsuario.VALIDADO).password("hash-anterior-ficticio").build();
        var vigente=Usuario.builder().id(1L).email(autenticado.getEmail())
                .rol(Rol.COMERCIO).estado(EstadoUsuario.VALIDADO).password("hash-distinto-ficticio").build();
        when(manager.authenticate(any())).thenReturn(new UsernamePasswordAuthenticationToken(autenticado,null,autenticado.getAuthorities()));
        when(bloqueos.porId(1L)).thenReturn(vigente);
        var tokens=new RefreshTokenService(repositorio,bloqueos);
        var auth=new AuthServiceImpl(manager,mock(JwtService.class),mock(IUsuarioService.class),intentos,tokens);
        var dto=new LoginDTO();dto.setEmail(autenticado.getEmail());dto.setPassword(UUID.randomUUID().toString());
        assertThrows(com.example.DA2Back.Seguridad.excepcion.CredencialesModificadasException.class,()->auth.login(dto));
        verifyNoInteractions(intentos,repositorio);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void passwordRealmenteIncorrectaConservaContadorYBloqueoExistente(boolean alcanzaLimite) {
        var manager=mock(AuthenticationManager.class);
        var intentos=mock(ControlIntentosLoginService.class);
        var tokens=mock(RefreshTokenService.class);
        when(manager.authenticate(any())).thenThrow(new org.springframework.security.authentication.BadCredentialsException("Inválida"));
        when(intentos.registrarIntentoFallido("cuenta@incorrecta.invalid")).thenReturn(alcanzaLimite);
        var auth=new AuthServiceImpl(manager,mock(JwtService.class),mock(IUsuarioService.class),intentos,tokens);
        var dto=new LoginDTO();dto.setEmail("cuenta@incorrecta.invalid");dto.setPassword(UUID.randomUUID().toString());
        if(alcanzaLimite) assertThrows(com.example.DA2Back.Seguridad.excepcion.DemasiadosIntentosException.class,()->auth.login(dto));
        else assertThrows(CredencialesInvalidasException.class,()->auth.login(dto));
        verify(intentos).registrarIntentoFallido(dto.getEmail());
        verify(intentos,never()).registrarLoginExitoso(any()); verifyNoInteractions(tokens);
    }
}
