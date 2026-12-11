# ADR-003: Patrón Factory para la creación segura de usuarios y entidades asociadas

- **Estado:** Aceptado
- **Fecha:** 2026-12-11
- **Módulos afectados:** `Seguridad`, `comercio`, `deposito`, `repartidor`

---

## 1. Contexto
En LogiRed la creación de cuentas de usuario tiene invariantes críticas de seguridad y dominio que varían según el origen del alta:
- El auto-registro público (`/auth/register`) solo admite `COMERCIO` y `REPARTIDOR`; debe rechazar explícitamente `ADMIN` (escalada de privilegios) y `DEPOSITO` (solo puede darlo de alta un comercio autenticado).
- Toda cuenta creada por registro o alta de depósito nace obligatoriamente en estado `EN_EVALUACION` (nunca `VALIDADO`, previniendo *Mass Assignment*), con la contraseña hasheada mediante **BCrypt** (`SEC-W04`).
- El administrador inicial (`AdminSeeder`) es la única vía autorizada para instanciar un usuario `ADMIN` en estado `VALIDADO`.
- Además, al registrar un `COMERCIO` o `REPARTIDOR` corresponde crear automáticamente la entidad de dominio vinculada (`Comercio` o `Repartidor` pendiente/inactivo).

---

## 2. Decisión
Centralizar toda la construcción de instancias `Usuario` y la creación de su entidad de dominio asociada en el componente **`UsuarioFactory`** (`Seguridad/negocio/UsuarioFactory.java`):
- `crearDesdeRegistro(RegisterDTO)`: valida que el rol no sea `ADMIN` ni `DEPOSITO`, codifica la clave con `PasswordEncoder` (BCrypt) y fija `EstadoUsuario.EN_EVALUACION`.
- `crearUsuarioDeposito(RegistroDepositoDTO)`: construye el responsable de depósito con `Rol.DEPOSITO` y estado `EN_EVALUACION`.
- `crearAdministrador(...)`: método dedicado invocado únicamente por `AdminSeeder`, creando `Rol.ADMIN` en estado `VALIDADO` con BCrypt.
- `crearEntidadRelacionada(RegisterDTO, Long usuarioId)`: según el subtipo (`RegistroComercioDTO` o `RegistroRepartidorDTO`), delega la creación del `Comercio` o del perfil `Repartidor` pendiente.

---

## 3. Alternativas descartadas

| Alternativa | Por qué se descartó |
| :--- | :--- |
| **Instanciar `Usuario.builder()` directamente en controladores o servicios de cada módulo** | Duplicaría el hashing con BCrypt y la asignación del estado inicial; un olvido en cualquier flujo podría guardar contraseñas en texto plano o cuentas ya validadas sin aprobación administrativa. |
| **Mappers estáticos (`UsuarioMapper.toEntity(dto)`) encargados del alta** | Un mapper estático no debe depender de beans de Spring (`PasswordEncoder`, `IComercio`, `IRepartidorService`) ni ejecutar reglas de negocio de creación de entidades relacionadas. |
| **Constructores sobrecargados dentro de la entidad JPA `Usuario`** | Acoplaría la entidad de persistencia al `PasswordEncoder` y a los DTOs de entrada, rompiendo la separación entre capas `dato`, `dto` y `negocio`. |

---

## 4. Consecuencias
- **Positivas:**
  - Garantía única de cumplimiento de `SEC-W04` (BCrypt en todas las vías de alta) y `B5` (imposibilidad de auto-validarse o auto-asignarse rol `ADMIN`).
  - Flujos de `UsuarioServiceImpl`, `AdminSeeder` y alta de depósitos más limpios y fáciles de auditar.
- **Trade-offs:**
  - `UsuarioFactory` coordina colaboradores de `comercio` y `repartidor` para `crearEntidadRelacionada`, por lo que sus tests unitarios requieren mockear `IComercio` e `IRepartidorService`.

---

## 5. Implementación y verificación en código
- **Producción:**
  - `DA2Back/src/main/java/com/example/DA2Back/Seguridad/negocio/UsuarioFactory.java`
  - Invocado por `UsuarioServiceImpl.java` y `AdminSeeder.java`
- **Pruebas automatizadas:**
  - `DA2Back/src/test/java/com/example/DA2Back/Seguridad/UsuarioFactoryTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/integration/RegistroRepartidorIntegrationTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/integration/AuditoriaSeguridadB2B5B6B9IntegrationTest.java` (`b5_registroRechazaRolAdminYIgnoraEstadoEIdForzados`)
  - `DA2Back/src/test/java/com/example/DA2Back/security/SecurityCriteriaMySqlIT.java` (`secW04_bcryptYLogsSinContrasenas`)
