package com.example.DA2Back.Seguridad.dato;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UsuarioRepository extends JpaRepository<Usuario, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Usuario u where u.id = :id")
    Optional<Usuario> findByIdForUpdate(@Param("id") Long id);

    Optional<Usuario> findByUsername(String username);

    boolean existsByEmail(String email);

    @Query("SELECT COUNT(u) > 0 FROM Usuario u WHERE u.DNI = :dni")
    boolean existsPorDni(@Param("dni") String dni);

    Optional<Usuario> findByEmail(String email);

    @Query("select u.id from Usuario u where u.email = :email")
    Optional<Long> findIdByEmail(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Usuario u where u.email = :email")
    Optional<Usuario> findByEmailForUpdate(@Param("email") String email);

    // Actualizacion acotada: no sobrescribe credenciales, permisos ni preferencias.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Usuario u set u.nombre = coalesce(:nombre, u.nombre), "
            + "u.apellido = coalesce(:apellido, u.apellido), "
            + "u.telefono = coalesce(:telefono, u.telefono) where u.email = :email")
    int actualizarDatosPersonales(@Param("email") String email,
            @Param("nombre") String nombre, @Param("apellido") String apellido,
            @Param("telefono") String telefono);

}
