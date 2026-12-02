package com.example.DA2Back.Seguridad.presentacion;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.DA2Back.Seguridad.dto.ActualizarTemaDTO;
import com.example.DA2Back.Seguridad.dto.ActualizarMiPerfilDTO;
import com.example.DA2Back.Seguridad.dto.ActualizarUsuarioAdminDTO;
import com.example.DA2Back.Seguridad.dto.CambiarPasswordAdminDTO;
import com.example.DA2Back.Seguridad.dto.CambiarMiPasswordDTO;
import com.example.DA2Back.Seguridad.dto.UsuarioResponseDTO;
import com.example.DA2Back.Seguridad.dto.perfilAdmin.ActualizarPerfilAdminDTO;
import com.example.DA2Back.Seguridad.dto.perfilAdmin.UsuarioAdminDetalleDTO;
import com.example.DA2Back.Seguridad.negocio.IUsuarioService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/usuarios")
@RequiredArgsConstructor
public class UsuarioController {

    private final IUsuarioService usuarioService;

    /** Devuelve el perfil del usuario autenticado (según el JWT recibido). */
    @GetMapping("/me")
    public ResponseEntity<UsuarioResponseDTO> obtenerMiPerfil(Authentication authentication) {
        return ResponseEntity.ok(usuarioService.obtenerPorEmail(authentication.getName()));
    }

    /** La identidad siempre procede de Spring Security; no se acepta un ID en el body. */
    @PatchMapping("/me")
    public ResponseEntity<UsuarioResponseDTO> actualizarMiPerfil(
            Authentication authentication, @Valid @RequestBody ActualizarMiPerfilDTO dto) {
        return ResponseEntity.ok(usuarioService.actualizarMiPerfil(authentication.getName(), dto));
    }

    /** Cambia la preferencia de tema (claro/oscuro) del usuario autenticado. */
    @PatchMapping("/me/tema")
    public ResponseEntity<UsuarioResponseDTO> actualizarMiTema(
            Authentication authentication,
            @Valid @RequestBody ActualizarTemaDTO dto) {
        return ResponseEntity.ok(usuarioService.actualizarTema(authentication.getName(), dto.getTema()));
    }

    @GetMapping("/admin/all")
    public ResponseEntity<List<UsuarioResponseDTO>> listar() {
        return ResponseEntity.ok(usuarioService.listarTodos());
    }

    @GetMapping("/admin/{id}")
    public ResponseEntity<UsuarioAdminDetalleDTO> obtenerDetalleAdmin(@PathVariable Long id) {
        return ResponseEntity.ok(usuarioService.obtenerDetalleAdmin(id));
    }

    @PatchMapping("/admin/{id}")
    public ResponseEntity<UsuarioResponseDTO> actualizarUsuarioAdmin(
            @PathVariable Long id,
            @Valid @RequestBody ActualizarUsuarioAdminDTO dto) {
        return ResponseEntity.ok(usuarioService.actualizarUsuarioAdmin(id, dto));
    }

    @PatchMapping("/admin/{id}/perfil")
    public ResponseEntity<UsuarioAdminDetalleDTO> actualizarPerfilAdmin(
            @PathVariable Long id,
            @Valid @RequestBody ActualizarPerfilAdminDTO dto) {
        return ResponseEntity.ok(usuarioService.actualizarPerfilAdmin(id, dto));
    }

    @PatchMapping("/admin/{id}/password")
    public ResponseEntity<Void> resetearPassword(
            @PathVariable Long id,
            @Valid @RequestBody CambiarPasswordAdminDTO dto) {
        usuarioService.resetearPasswordAdmin(id, dto);
        return ResponseEntity.noContent().build();
    }

    /** Reautenticacion de la cuenta propia; nunca recibe el ID de otro usuario. */
    @PatchMapping("/me/password")
    public ResponseEntity<Void> cambiarMiPassword(Authentication authentication,
            @Valid @RequestBody CambiarMiPasswordDTO dto) {
        usuarioService.cambiarMiPassword(authentication.getName(), dto);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/admin/{id}/validar")
    public ResponseEntity<UsuarioResponseDTO> validar(@PathVariable Long id) {
        return ResponseEntity.ok(usuarioService.validar(id));
    }

    @PatchMapping("/admin/{id}/rechazar")
    public ResponseEntity<UsuarioResponseDTO> rechazar(@PathVariable Long id) {
        return ResponseEntity.ok(usuarioService.rechazar(id));
    }

    @PatchMapping("/admin/{id}/bloquear")
    public ResponseEntity<UsuarioResponseDTO> bloquear(@PathVariable Long id) {
        return ResponseEntity.ok(usuarioService.bloquear(id));
    }

    @PatchMapping("/admin/{id}/desbloquear")
    public ResponseEntity<UsuarioResponseDTO> desbloquear(@PathVariable Long id) {
        return ResponseEntity.ok(usuarioService.desbloquear(id));
    }
}
