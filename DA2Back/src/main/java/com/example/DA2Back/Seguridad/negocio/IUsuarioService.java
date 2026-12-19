package com.example.DA2Back.Seguridad.negocio;

import java.util.List;

import com.example.DA2Back.deposito.dto.AsociarDepositoDTO;
import com.example.DA2Back.deposito.dto.DepositoResponseDTO;
import com.example.DA2Back.Seguridad.dato.TemaInterfaz;
import com.example.DA2Back.Seguridad.dto.ActualizarUsuarioAdminDTO;
import com.example.DA2Back.Seguridad.dto.ActualizarMiPerfilDTO;
import com.example.DA2Back.Seguridad.dto.CambiarPasswordAdminDTO;
import com.example.DA2Back.Seguridad.dto.CambiarMiPasswordDTO;
import com.example.DA2Back.Seguridad.dto.RegisterDTO;
import com.example.DA2Back.Seguridad.dto.RegistroDepositoDTO;
import com.example.DA2Back.Seguridad.dto.UsuarioResponseDTO;
import com.example.DA2Back.Seguridad.dto.perfilAdmin.ActualizarPerfilAdminDTO;
import com.example.DA2Back.Seguridad.dto.perfilAdmin.UsuarioAdminDetalleDTO;

public interface IUsuarioService {
    UsuarioResponseDTO registrar(RegisterDTO dto);
    /**
     * Da de alta un depósito (y su usuario responsable) vinculado al comercio
     * del usuario COMERCIO indicado.
     */
    DepositoResponseDTO registrarDepositoParaComercio(RegistroDepositoDTO dto, Long usuarioComercioId);
    List<UsuarioResponseDTO> listarTodos();
    UsuarioResponseDTO obtenerPorId(Long id);
    UsuarioResponseDTO obtenerPorEmail(String email);
    UsuarioResponseDTO actualizarMiPerfil(String email, ActualizarMiPerfilDTO dto);
    UsuarioResponseDTO actualizarUsuarioAdmin(Long id, ActualizarUsuarioAdminDTO dto);
    void resetearPasswordAdmin(Long id, CambiarPasswordAdminDTO dto);
    void cambiarMiPassword(String email, CambiarMiPasswordDTO dto);
    /** Fija una contraseña nueva sin pedir la actual (flujo "olvidé mi contraseña") y revoca las sesiones. */
    void restablecerPassword(Long usuarioId, String passwordNueva);
    UsuarioResponseDTO validar(Long id);
    UsuarioResponseDTO rechazar(Long id);
    UsuarioResponseDTO bloquear(Long id);
    UsuarioResponseDTO desbloquear(Long id);
    void asociarDepositoAComercio(AsociarDepositoDTO dto);
    boolean existePorId(Long id);
    UsuarioAdminDetalleDTO obtenerDetalleAdmin(Long id);
    UsuarioAdminDetalleDTO actualizarPerfilAdmin(Long id, ActualizarPerfilAdminDTO dto);
    UsuarioResponseDTO actualizarTema(String email, TemaInterfaz tema);
}
