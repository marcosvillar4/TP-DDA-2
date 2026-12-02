package com.example.DA2Back.Seguridad.negocio;

import com.example.DA2Back.Seguridad.dato.UsuarioRepository;
import com.example.DA2Back.Seguridad.dto.CambiarMiPasswordDTO;
import com.example.DA2Back.Seguridad.excepcion.DemasiadosIntentosException;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LimiteAntesDeBloqueoTest {
    @Test void limiteExcedidoNoAdquiereLockNiVerificaPassword() {
        var usuarios=mock(UsuarioRepository.class);
        var bloqueos=mock(BloqueoCredencialesService.class);
        var encoder=mock(PasswordEncoder.class);
        var tokens=mock(RefreshTokenService.class);
        var limite=mock(LimiteCambioPassword.class);
        when(usuarios.findIdByEmail("cuenta@limite.invalid")).thenReturn(Optional.of(7L));
        doThrow(new DemasiadosIntentosException("Límite de prueba",60)).when(limite).registrar(7L);
        var servicio=new UsuarioServiceImpl(usuarios,null,null,null,null,null,encoder,null,null,bloqueos,tokens,limite);
        assertThrows(DemasiadosIntentosException.class,()->servicio.cambiarMiPassword("cuenta@limite.invalid",new CambiarMiPasswordDTO()));
        verifyNoInteractions(bloqueos,encoder,tokens);
        verify(usuarios).findIdByEmail("cuenta@limite.invalid"); verifyNoMoreInteractions(usuarios);
    }
}
