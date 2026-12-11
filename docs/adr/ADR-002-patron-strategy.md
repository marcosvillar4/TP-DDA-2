# ADR-002: Patrón Strategy para perfiles por rol, mapas, pasarela de pago y transportistas

- **Estado:** Aceptado
- **Fecha:** 2026-12-11
- **Módulos afectados:** `Seguridad`, `mapas`, `pago`, `transportista`

---

## 1. Contexto
En varios puntos de LogiRed una misma operación conceptual tiene algoritmos o integraciones intercambiables según el **rol del usuario** o la **configuración del entorno**:
1. **Edición administrativa de perfiles por rol:** un `ADMIN` edita atributos específicos distintos según si el usuario es `COMERCIO` (razón social, CUIT, dirección), `DEPOSITO` (nombre y dirección del depósito) o `REPARTIDOR` (patente, zona, vehículo).
2. **Proveedores de mapas y ruteo:** la aplicación debe poder operar sin red en tests y CI (`local` por Haversine), gratis con OpenStreetMap (`osm`: Nominatim + OSRM) o con Google Maps (`google`: Geocoding + Routes API).
3. **Integración con transportistas externos:** el envío externo puede ejecutarse contra el servicio SOAP real (`transportista-legado`) o mediante un adaptador simulado cuando SOAP está deshabilitado.
4. **Pasarela de pago:** el procesamiento de tarjeta/transferencia debe poder reemplazarse sin modificar `PagoService`.

---

## 2. Decisión
Aplicar el **patrón Strategy** mediante interfaces de negocio y resolución dinámica por Spring:
- **Perfiles administrativos:** interfaz `IPerfilAdmin` con implementaciones `PerfilComercioAdmin`, `PerfilDepositoAdmin` y `PerfilRepartidorAdmin`, registradas automáticamente por `ResolverPerfilAdmin` en un `Map<Rol, IPerfilAdmin>` (falla rápido al arrancar si dos estrategias declaran el mismo rol).
- **Mapas:** interfaz `ProveedorMapas` con `OsmProveedorMapas` y `GoogleMapsProveedorMapas`, seleccionadas por `ServicioMapas` según `app.mapas.proveedor` con fallback local determinista.
- **Transportistas externos:** interfaz `TransportistaExternoPort` implementada por `TransportistaSoapAdapter` (con `CircuitBreaker` y `SoapEnvioClient`) y `TransportistaSimuladoAdapter`.
- **Pagos:** interfaz `PasarelaPago` implementada por `PasarelaPagoSimulada`, inyectada en `PagoService`.

---

## 3. Alternativas descartadas

| Alternativa | Por qué se descartó |
| :--- | :--- |
| **Condicionales `if (rol == ...)` / `if (proveedor.equals(...))` dentro del servicio principal** | Acopla el servicio a todas las dependencias (repositorios de comercio/depósito/repartidor o clientes HTTP/SOAP) en una sola clase monolítica, dificultando el testing aislado y violando Open/Closed. |
| **Acoplarse a un único proveedor externo real (solo Google Maps / solo SOAP activo)** | Rompe la reproducibilidad en entornos sin API key o sin acceso a internet (criterio G1 de build reproducible) y vuelve inestables los tests automatizados. |
| **Herencia múltiple de servicios (`ComercioUsuarioService`, `DepositoUsuarioService`, etc.)** | Duplica el flujo común de validación y persistencia de `Usuario` y obliga al controlador a conocer subtipos de servicio. |

---

## 4. Consecuencias
- **Positivas:**
  - Permite alternar comportamiento por configuración (`MAPAS_PROVEEDOR=local|osm|google`, `TRANSPORTISTA_SOAP_HABILITADO=true|false`) sin tocar código.
  - En `ResolverPerfilAdmin`, agregar un rol futuro solo requiere un nuevo `@Component implements IPerfilAdmin`.
  - Facilita mocks y tests unitarios de alta cobertura y mutación (85%–94% en PIT en estos paquetes).
- **Trade-offs:**
  - Requiere disciplina para mantener los contratos de interfaz acotados y compatibles entre todas las estrategias.

---

## 5. Implementación y verificación en código
- **Producción:**
  - `DA2Back/src/main/java/com/example/DA2Back/Seguridad/negocio/StrategyPerfilAdmin/IPerfilAdmin.java`
  - `DA2Back/src/main/java/com/example/DA2Back/Seguridad/negocio/StrategyPerfilAdmin/ResolverPerfilAdmin.java`
  - `PerfilComercioAdmin.java`, `PerfilDepositoAdmin.java`, `PerfilRepartidorAdmin.java`
  - `DA2Back/src/main/java/com/example/DA2Back/mapas/ProveedorMapas.java`, `OsmProveedorMapas.java`, `GoogleMapsProveedorMapas.java`, `ServicioMapas.java`
  - `DA2Back/src/main/java/com/example/DA2Back/transportista/negocio/TransportistaExternoPort.java`, `TransportistaSoapAdapter.java`, `TransportistaSimuladoAdapter.java`
  - `DA2Back/src/main/java/com/example/DA2Back/pago/negocio/PasarelaPago.java`, `PasarelaPagoSimulada.java`
- **Pruebas automatizadas:**
  - `DA2Back/src/test/java/com/example/DA2Back/Seguridad/PerfilAdminStrategiesTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/mapas/ServicioMapasTest.java` y `GoogleMapsProveedorMapasTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/transportista/integracion/TransportistaSoapAdapterTest.java`
  - `DA2Back/src/test/java/com/example/DA2Back/pago/negocio/PasarelaPagoSimuladaTest.java`
