#!/usr/bin/env python3
"""
Genera postman/logired.postman_collection.json = coleccion de seguridad/humo del equipo
(postman/origen/logired.postman_collection.json, carpetas 01-07, NO se modifica)
+ coleccion de API completa (carpetas 08-22, definidas en este script).

Uso:  python3 postman/generar_coleccion.py
Luego: newman run postman/logired.postman_collection.json --env-var baseUrl=http://localhost:8081

Cada endpoint del backend tiene al menos un caso de exito y uno de error
(criterio Eje B: "todos los endpoints con al menos un caso de exito y uno de error").
Las aserciones marcadas con TOLERANTE aceptan mas de un codigo porque el resultado
depende de la concurrencia (asignador automatico de pedidos) o del estado de los datos.
"""
import json
import os

TOK = {"A": "{{tokenAdmin}}", "C": "{{tokenComercio}}", "R": "{{tokenRepartidor}}", "D": "{{tokenDeposito}}"}
NOEXISTE = "999999"


# ----------------------------------------------------------------- helpers
def _body(body):
    if body is None:
        return None
    raw = json.dumps(body, ensure_ascii=False, indent=2)
    # "#var" -> {{var}} sin comillas (ids numericos)
    import re
    raw = re.sub(r'"#(\w+)"', r"{{\1}}", raw)
    return raw


def _url(path, query):
    raw = "{{baseUrl}}" + path
    segs = [s for s in path.split("/") if s]
    u = {"raw": raw, "host": ["{{baseUrl}}"], "path": segs}
    if query:
        u["raw"] += "?" + "&".join(f"{k}={v}" for k, v in query.items())
        u["query"] = [{"key": k, "value": str(v)} for k, v in query.items()]
    return u


def R(name, method, path, tok=None, body=None, codes=(200,), query=None,
      save=None, checks=None, js=None, pre=None, headers=None, expect_js=None, desc=None):
    """
    codes      codigos HTTP aceptados
    expect_js  expresion JS que devuelve el array de codigos (reemplaza a codes)
    save       [(variable, expresion_js_sobre_j)] se guarda solo si la respuesta es 2xx
    checks     [(etiqueta, expresion_js_sobre_j)] se verifican solo si la respuesta es 2xx
    js         JS libre adicional (post-respuesta)
    pre        JS libre pre-request
    """
    hdr = []
    if tok:
        hdr.append({"key": "Authorization", "value": "Bearer " + TOK.get(tok, tok)})
    if body is not None:
        hdr.append({"key": "Content-Type", "value": "application/json"})
    for k, v in (headers or {}).items():
        hdr.append({"key": k, "value": v})

    exp = expect_js if expect_js else json.dumps(list(codes))
    lines = [
        f'const esperados = {exp};',
        'pm.test("Status esperado: " + esperados.join(" | ") + " (obtenido " + pm.response.code + ")", function () {',
        '  pm.expect(pm.response.code).to.be.oneOf(esperados);',
        '});',
        'pm.test("Tiempo de respuesta < 3000 ms", function () {',
        '  pm.expect(pm.response.responseTime).to.be.below(3000);',
        '});',
        'const ok2xx = pm.response.code >= 200 && pm.response.code < 300;',
        'let j = null;',
        'if (ok2xx) { try { j = pm.response.json(); } catch (e) { j = null; } }',
    ]
    for label, expr in (checks or []):
        lines += [
            f'if (ok2xx && j !== null) {{ pm.test({json.dumps(label, ensure_ascii=False)}, function () {{',
            f'  pm.expect(Boolean({expr})).to.be.true;',
            '}); }',
        ]
    for var, expr in (save or []):
        lines += [
            f'if (ok2xx && j !== null) {{ try {{ const v = ({expr}); if (v !== undefined && v !== null) '
            f'pm.collectionVariables.set("{var}", String(v)); }} catch (e) {{}} }}',
        ]
    if js:
        lines.append(js)

    item = {
        "name": name,
        "event": [{"listen": "test", "script": {"type": "text/javascript", "exec": lines}}],
        "request": {
            "method": method,
            "header": hdr,
            "url": _url(path, query),
        },
    }
    if pre:
        item["event"].insert(0, {"listen": "prerequest", "script": {"type": "text/javascript", "exec": pre.split("\n")}})
    b = _body(body)
    if b is not None:
        item["request"]["body"] = {"mode": "raw", "raw": b, "options": {"raw": {"language": "json"}}}
    if desc:
        item["request"]["description"] = desc
    return item


def F(name, items, desc=None):
    f = {"name": name, "item": items}
    if desc:
        f["description"] = desc
    return f


def pedido_body(qty=1, tipo="LOGIRED", prod="#productoId", extra=None):
    b = {
        "comercioId": "#comercioId",
        "depositoId": "#depositoId",
        "direccionOrigen": "Castro Barros 450, CABA",
        "direccionDestino": "Av. Corrientes 1234, CABA",
        "tipoEnvio": tipo,
        "detalles": [{"productoId": prod, "cantidad": qty}],
    }
    if extra:
        b.update(extra)
    return b


def login_item(name, email_var, token_var, user_var):
    return R(name, "POST", "/auth/login", None,
             {"email": "{{" + email_var + "}}", "password": "{{passwordSeed}}"}, (200,),
             checks=[("Devuelve token y refreshToken", "j.token && j.refreshToken")],
             save=[(token_var, "j.token"), (user_var, "j.id"), (token_var.replace("token", "refresh"), "j.refreshToken")])


# ----------------------------------------------------------------- 00 setup
setup = F("00 - Setup (login y descubrimiento de ids)", [
    login_item("SETUP-01 Login ADMIN", "emailAdmin", "tokenAdmin", "idUsuarioAdmin"),
    login_item("SETUP-02 Login COMERCIO (Urban Shoes)", "emailComercio", "tokenComercio", "idUsuarioComercio"),
    login_item("SETUP-03 Login REPARTIDOR", "emailRepartidor", "tokenRepartidor", "idUsuarioRepartidor"),
    login_item("SETUP-04 Login DEPOSITO (Central)", "emailDeposito", "tokenDeposito", "idUsuarioDeposito"),
    R("SETUP-05 Mi comercio", "GET", "/comercios/me", "C", save=[
        ("comercioId", "j.id"), ("comercioNombre", "j.nombreComercial"), ("comercioRazon", "j.razonSocial"),
        ("comercioDireccion", "j.direccion"), ("comercioCuit", "j.cuit"),
        ("comercioTelefono", "j.telefono || '+54 11 4321-8765'"), ("comercioEmail", "j.email || 'contacto@urbanshoes.com'")]),
    R("SETUP-06 Mi deposito", "GET", "/depositos/me", "D", save=[("depositoId", "j.id")]),
    R("SETUP-07 Productos del comercio", "GET", "/productos/comercio/{{comercioId}}", "C",
      checks=[("Hay productos sembrados", "Array.isArray(j) && j.length > 0")],
      save=[("productoId", "(j.find(p => p.sku === 'US-005') || j[0]).id"),
            ("productoId2", "(j.find(p => p.sku === 'US-001') || j[0]).id")]),
    R("SETUP-08 Inventario del comercio", "GET", "/inventarios/comercio/{{comercioId}}", "C", save=[("inventarioId", "j.id")]),
    R("SETUP-09 Items del inventario", "GET", "/items-inventario/inventario/{{inventarioId}}", "C",
      save=[("itemId", "j[0].id")]),
    R("SETUP-10 Repartidores (admin)", "GET", "/repartidores", "A",
      save=[("repartidorId", "(j.find(r => r.estado === 'DISPONIBLE') || j[0]).id")]),
    R("SETUP-11 Repartidores sin perfil disponibles", "GET", "/repartidores/usuarios-disponibles", "A",
      js=('const hay = ok2xx && Array.isArray(j) && j.length > 0;\n'
          'pm.collectionVariables.set("repDisponibleUsuarioId", hay ? String(j[0].id || j[0].usuarioId) : "");\n'
          'pm.collectionVariables.set("_sinDisponible", hay ? "" : "1");')),
])

# ----------------------------------------------------------------- 01 auth
LOGIN_C = {"email": "{{emailComercio}}", "password": "{{passwordSeed}}"}
auth = F("01 - Auth", [
    R("AUTH-01 Registro COMERCIO ok", "POST", "/auth/register", None, {
        "rol": "COMERCIO", "email": "qa.com.{{runId}}@test.com", "password": "Password123!",
        "nombre": "QA", "apellido": "Comercio", "dni": "{{dniNuevo}}", "telefono": "+54 11 4000-9999",
        "nombreComercial": "QA Shop {{runId}}", "razonSocial": "QA SA", "cuit": "{{cuitNuevo}}",
        "direccion": "Av. Rivadavia 1000, CABA"}, (201,),
      checks=[("Estado inicial EN_EVALUACION", "j.estado === 'EN_EVALUACION'"), ("Rol COMERCIO", "j.rol === 'COMERCIO'"),
              ("No expone password", "!('password' in j)")],
      save=[("nuevoUsuarioId", "j.id")]),
    R("AUTH-02 Registro con email duplicado -> 409", "POST", "/auth/register", None, {
        "rol": "COMERCIO", "email": "qa.com.{{runId}}@test.com", "password": "Password123!",
        "nombre": "QA", "apellido": "Dup", "dni": "{{dniNuevo}}9", "telefono": "+54 11 4000-9999",
        "nombreComercial": "Dup", "razonSocial": "Dup SA", "cuit": "20-00000000-1", "direccion": "X 1"}, (409,)),
    R("AUTH-03 Registro con email invalido -> 400", "POST", "/auth/register", None, {
        "rol": "COMERCIO", "email": "no-es-un-email", "password": "Password123!", "nombre": "QA", "apellido": "X",
        "dni": "1", "telefono": "1", "nombreComercial": "X", "razonSocial": "X", "cuit": "1", "direccion": "X"}, (400,)),
    R("AUTH-04 Registro con password corta -> 400", "POST", "/auth/register", None, {
        "rol": "COMERCIO", "email": "corta.{{runId}}@test.com", "password": "123", "nombre": "QA", "apellido": "X",
        "dni": "1", "telefono": "1", "nombreComercial": "X", "razonSocial": "X", "cuit": "1", "direccion": "X"}, (400,)),
    R("AUTH-05 Registro con rol ADMIN -> rechazado", "POST", "/auth/register", None, {
        "rol": "ADMIN", "email": "admin.{{runId}}@test.com", "password": "Password123!", "nombre": "QA",
        "apellido": "X", "dni": "2", "telefono": "1"}, (400,)),
    R("AUTH-06 Registro REPARTIDOR ok", "POST", "/auth/register", None, {
        "rol": "REPARTIDOR", "email": "qa.rep.{{runId}}@test.com", "password": "Password123!",
        "nombre": "QA", "apellido": "Repartidor", "dni": "{{dniNuevo}}1", "telefono": "+54 11 4000-8888",
        "vehiculo": "Moto QA", "patente": "{{patenteNueva}}", "zona": "CABA"}, (201,),
      checks=[("Rol REPARTIDOR", "j.rol === 'REPARTIDOR'")], save=[("repUsuarioId", "j.id")]),
    R("AUTH-06b Registro REPARTIDOR #2 ok (se validara para probar la gestion de repartidores)", "POST", "/auth/register", None, {
        "rol": "REPARTIDOR", "email": "qa.rep3.{{runId}}@test.com", "password": "Password123!",
        "nombre": "QA", "apellido": "Repartidor Dos", "dni": "{{dniNuevo}}6", "telefono": "+54 11 4000-8889",
        "vehiculo": "Bicicleta QA", "patente": "{{patenteNueva4}}", "zona": "CABA"}, (201,),
      save=[("rep2UsuarioId", "j.id")]),
    R("AUTH-07 Registro REPARTIDOR con patente invalida -> 400", "POST", "/auth/register", None, {
        "rol": "REPARTIDOR", "email": "qa.rep2.{{runId}}@test.com", "password": "Password123!",
        "nombre": "QA", "apellido": "X", "dni": "3", "telefono": "1",
        "vehiculo": "Moto", "patente": "123-INVALIDA", "zona": "CABA"}, (400,)),
    R("AUTH-08 Resolver comercio nuevo (admin)", "GET", "/comercios", "A",
      checks=[("Existe el comercio recien registrado", "j.some(c => String(c.usuarioId) === pm.collectionVariables.get('nuevoUsuarioId'))")],
      save=[("nuevoComercioId", "j.find(c => String(c.usuarioId) === pm.collectionVariables.get('nuevoUsuarioId')).id")]),
    R("AUTH-09 Resolver perfil del repartidor #2 (admin)", "GET", "/repartidores", "A",
      save=[("repNuevoId", "(j.find(r => String(r.usuarioId) === pm.collectionVariables.get('rep2UsuarioId')) || {}).id")]),
    R("AUTH-10 Login ok devuelve JWT + refresh", "POST", "/auth/login", None, LOGIN_C, (200,),
      checks=[("Token con 3 segmentos", "j.token.split('.').length === 3"), ("Rol COMERCIO", "j.rol === 'COMERCIO'"),
              ("No expone password", "!('password' in j)")],
      save=[("refreshA", "j.refreshToken")]),
    R("AUTH-11 Login con credenciales inexistentes -> 401", "POST", "/auth/login", None,
      {"email": "no.existe.{{runId}}@test.com", "password": "ClaveIncorrecta1!"}, (401,)),
    R("AUTH-12 Login con inyeccion SQL en email -> 401 (no 5xx)", "POST", "/auth/login", None,
      {"email": "' OR '1'='1' --", "password": "x"}, (401, 400)),
    R("AUTH-13 Refresh ok (rota el token)", "POST", "/auth/refresh", None, {"refreshToken": "{{refreshA}}"}, (200,),
      checks=[("Nuevo refresh distinto al anterior", "j.refreshToken && j.refreshToken !== pm.collectionVariables.get('refreshA')"),
              ("Nuevo access token", "j.token")],
      save=[("refreshB", "j.refreshToken")]),
    R("AUTH-14 Refresh reutilizado (ya rotado) -> 401", "POST", "/auth/refresh", None, {"refreshToken": "{{refreshA}}"}, (401,)),
    R("AUTH-15 Refresh inexistente -> 401", "POST", "/auth/refresh", None, {"refreshToken": "token-que-no-existe"}, (401,)),
    R("AUTH-16 Refresh sin cuerpo valido -> 400", "POST", "/auth/refresh", None, {}, (400,)),
    R("AUTH-17 Logout ok revoca el refresh", "POST", "/auth/logout", None, {"refreshToken": "{{refreshB}}"}, (200,),
      checks=[("Mensaje de confirmacion", "j.mensaje")]),
    R("AUTH-18 Refresh tras logout -> 401", "POST", "/auth/refresh", None, {"refreshToken": "{{refreshB}}"}, (401,)),
    R("AUTH-19 Logout sin cuerpo valido -> 400", "POST", "/auth/logout", None, {}, (400,)),
    R("AUTH-20 Alias /refresh con token invalido -> 401", "POST", "/refresh", None, {"refreshToken": "x"}, (401,)),
    R("AUTH-21 Alias /logout sin cuerpo valido -> 400", "POST", "/logout", None, {}, (400,)),
])

# ----------------------------------------------------------------- 02 usuarios
NID = "{{nuevoUsuarioId}}"
usuarios = F("02 - Usuarios", [
    R("USR-01 GET /usuarios/me ok", "GET", "/usuarios/me", "C", checks=[("Es el usuario comercio", "j.email === pm.collectionVariables.get('emailComercio')")]),
    R("USR-02 GET /usuarios/me sin token -> 401", "GET", "/usuarios/me", None, codes=(401,)),
    R("USR-03 PATCH /usuarios/me/tema OSCURO ok", "PATCH", "/usuarios/me/tema", "C", {"tema": "OSCURO"}, (200,),
      checks=[("Tema actualizado", "j.tema === 'OSCURO'")]),
    R("USR-04 PATCH /usuarios/me/tema invalido -> 400", "PATCH", "/usuarios/me/tema", "C", {"tema": "VERDE"}, (400,)),
    R("USR-05 Restaurar tema CLARO", "PATCH", "/usuarios/me/tema", "C", {"tema": "CLARO"}, (200,)),
    R("USR-06 GET /usuarios/admin/all (admin)", "GET", "/usuarios/admin/all", "A", checks=[("Es un listado", "Array.isArray(j) && j.length > 0")]),
    R("USR-07 GET /usuarios/admin/all como comercio -> 403 (BFLA)", "GET", "/usuarios/admin/all", "C", codes=(403,)),
    R("USR-08 GET /usuarios/admin/{id} ok", "GET", f"/usuarios/admin/{NID}", "A"),
    R("USR-09 GET /usuarios/admin/{id} inexistente -> 404", "GET", f"/usuarios/admin/{NOEXISTE}", "A", codes=(404,)),
    R("USR-10 PATCH /usuarios/admin/{id} ok", "PATCH", f"/usuarios/admin/{NID}", "A", {
        "nombre": "QA", "apellido": "Editado", "telefono": "+54 11 4000-7777",
        "email": "qa.com.{{runId}}@test.com", "dni": "{{dniNuevo}}"}, (200,),
      checks=[("Apellido actualizado", "j.apellido === 'Editado'")]),
    R("USR-11 PATCH /usuarios/admin/{id} email invalido -> 400", "PATCH", f"/usuarios/admin/{NID}", "A", {
        "nombre": "QA", "apellido": "X", "telefono": "1", "email": "invalido", "dni": "1"}, (400,)),
    R("USR-12 PATCH /usuarios/admin/{id} como comercio -> 403", "PATCH", f"/usuarios/admin/{NID}", "C", {
        "nombre": "X", "apellido": "X", "telefono": "1", "email": "x@x.com", "dni": "1"}, (403,)),
    R("USR-13 PATCH /usuarios/admin/{id}/perfil COMERCIO ok", "PATCH", f"/usuarios/admin/{NID}/perfil", "A", {
        "rol": "COMERCIO", "nombreComercial": "QA Shop Editado {{runId}}", "razonSocial": "QA SA",
        "cuit": "{{cuitNuevo}}", "direccion": "Av. Rivadavia 1000, CABA", "telefono": "+54 11 4000-9999",
        "email": "qa.com.{{runId}}@test.com"}, (200,)),
    R("USR-14 PATCH /usuarios/admin/{id}/perfil como comercio -> 403", "PATCH", f"/usuarios/admin/{NID}/perfil", "C",
      {"rol": "COMERCIO", "nombreComercial": "Hack"}, (403,)),
    R("USR-15 PATCH /usuarios/admin/{id}/password ok", "PATCH", f"/usuarios/admin/{NID}/password", "A",
      {"passwordNuevo": "NuevaClave123!"}, (200, 204)),
    R("USR-16 PATCH /usuarios/admin/{id}/password corta -> 400", "PATCH", f"/usuarios/admin/{NID}/password", "A",
      {"passwordNuevo": "123"}, (400,)),
    R("USR-17 Validar usuario EN_EVALUACION ok", "PATCH", f"/usuarios/admin/{NID}/validar", "A", codes=(200,),
      checks=[("Estado VALIDADO", "j.estado === 'VALIDADO'")]),
    R("USR-18 Validar usuario ya validado -> 400 (State)", "PATCH", f"/usuarios/admin/{NID}/validar", "A", codes=(400,)),
    R("USR-19 Rechazar usuario VALIDADO -> 400 (State)", "PATCH", f"/usuarios/admin/{NID}/rechazar", "A", codes=(400,)),
    R("USR-20 Desbloquear usuario no bloqueado -> 400 (State)", "PATCH", f"/usuarios/admin/{NID}/desbloquear", "A", codes=(400,)),
    R("USR-21 Bloquear usuario VALIDADO ok", "PATCH", f"/usuarios/admin/{NID}/bloquear", "A", codes=(200,),
      checks=[("Estado BLOQUEADO", "j.estado === 'BLOQUEADO'")]),
    R("USR-22 Bloquear usuario ya bloqueado -> 400 (State)", "PATCH", f"/usuarios/admin/{NID}/bloquear", "A", codes=(400,)),
    R("USR-23 Desbloquear ok", "PATCH", f"/usuarios/admin/{NID}/desbloquear", "A", codes=(200,),
      checks=[("Estado VALIDADO", "j.estado === 'VALIDADO'")]),
    R("USR-24 Rechazar usuario EN_EVALUACION (repartidor) ok", "PATCH", "/usuarios/admin/{{repUsuarioId}}/rechazar", "A", codes=(200,),
      checks=[("Estado RECHAZADO", "j.estado === 'RECHAZADO'")]),
    R("USR-25 Validar usuario RECHAZADO -> 400 (State)", "PATCH", "/usuarios/admin/{{repUsuarioId}}/validar", "A", codes=(400,)),
    R("USR-26 Validar usuario inexistente -> 404", "PATCH", f"/usuarios/admin/{NOEXISTE}/validar", "A", codes=(404,)),
    R("USR-27 Rechazar usuario inexistente -> 404", "PATCH", f"/usuarios/admin/{NOEXISTE}/rechazar", "A", codes=(404,)),
    R("USR-28 Bloquear usuario inexistente -> 404", "PATCH", f"/usuarios/admin/{NOEXISTE}/bloquear", "A", codes=(404,)),
    R("USR-29 Desbloquear usuario inexistente -> 404", "PATCH", f"/usuarios/admin/{NOEXISTE}/desbloquear", "A", codes=(404,)),
    # --- autogestion del usuario (usa el usuario nuevo ya VALIDADO, con la clave fijada en USR-15)
    R("USR-30 Login del usuario nuevo validado", "POST", "/auth/login", None,
      {"email": "qa.com.{{runId}}@test.com", "password": "NuevaClave123!"}, (200,),
      checks=[("Devuelve token", "j.token")], save=[("tokenNuevo", "j.token")]),
    R("USR-31 PATCH /usuarios/me ok", "PATCH", "/usuarios/me", "{{tokenNuevo}}",
      {"nombre": "QA", "apellido": "Propio", "telefono": "+54 11 4000-5555"}, (200,),
      checks=[("Apellido actualizado", "j.apellido === 'Propio'")]),
    R("USR-32 PATCH /usuarios/me sin datos -> 400", "PATCH", "/usuarios/me", "{{tokenNuevo}}", {}, (400,)),
    R("USR-33 PATCH /usuarios/me sin token -> 401", "PATCH", "/usuarios/me", None, {"nombre": "X"}, (401,)),
    R("USR-34 PATCH /usuarios/me con telefono invalido -> 400", "PATCH", "/usuarios/me", "{{tokenNuevo}}", {"telefono": "abc"}, (400,)),
    R("USR-35 PATCH /usuarios/me/password con confirmacion distinta -> 400", "PATCH", "/usuarios/me/password", "{{tokenNuevo}}",
      {"passwordActual": "NuevaClave123!", "passwordNuevo": "OtraClave456!", "confirmacionPassword": "Distinta789!"}, (400,)),
    R("USR-36 PATCH /usuarios/me/password con clave actual incorrecta -> rechazado", "PATCH", "/usuarios/me/password", "{{tokenNuevo}}",
      {"passwordActual": "ClaveEquivocada1!", "passwordNuevo": "OtraClave456!", "confirmacionPassword": "OtraClave456!"}, (400, 401, 403),
      desc="TOLERANTE: segun la implementacion devuelve 400, 401 o 403."),
    R("USR-37 PATCH /usuarios/me/password sin token -> 401", "PATCH", "/usuarios/me/password", None,
      {"passwordActual": "x", "passwordNuevo": "y", "confirmacionPassword": "y"}, (401,)),
    R("USR-38 PATCH /usuarios/me/password ok", "PATCH", "/usuarios/me/password", "{{tokenNuevo}}",
      {"passwordActual": "NuevaClave123!", "passwordNuevo": "OtraClave456!", "confirmacionPassword": "OtraClave456!"}, (200, 204)),
])

# ----------------------------------------------------------------- 03 comercios
comercios = F("03 - Comercios", [
    R("COM-01 GET /comercios (admin)", "GET", "/comercios", "A", checks=[("Es un listado", "Array.isArray(j) && j.length > 0")]),
    R("COM-02 GET /comercios sin token -> 401", "GET", "/comercios", None, codes=(401,)),
    R("COM-03 GET /comercios/me (comercio)", "GET", "/comercios/me", "C", checks=[("Id coincide", "String(j.id) === pm.collectionVariables.get('comercioId')")]),
    R("COM-04 GET /comercios/me como repartidor -> 403", "GET", "/comercios/me", "R", codes=(403,)),
    R("COM-05 GET /comercios/{id}", "GET", "/comercios/{{comercioId}}", "A"),
    R("COM-06 GET /comercios/{id} inexistente -> 404", "GET", f"/comercios/{NOEXISTE}", "A", codes=(404,)),
    R("COM-07 PUT /comercios/{id} (dueño) ok", "PUT", "/comercios/{{comercioId}}", "C", {
        "nombreComercial": "{{comercioNombre}}", "razonSocial": "{{comercioRazon}}", "direccion": "{{comercioDireccion}}",
        "cuit": "{{comercioCuit}}", "telefono": "{{comercioTelefono}}", "email": "{{comercioEmail}}"}, (200,)),
    R("COM-08 PUT /comercios/{id} de otro comercio -> 403 (BOLA)", "PUT", "/comercios/{{nuevoComercioId}}", "C", {
        "nombreComercial": "Hack"}, (403,)),
    R("COM-09 PUT /comercios/{id} como deposito -> 403", "PUT", "/comercios/{{comercioId}}", "D", {"nombreComercial": "Hack"}, (403,)),
    R("COM-10 DELETE /comercios/{id} como comercio -> 403", "DELETE", "/comercios/{{nuevoComercioId}}", "C", codes=(403,)),
    R("COM-11 DELETE /comercios/{id} inexistente -> 404", "DELETE", f"/comercios/{NOEXISTE}", "A", codes=(404,)),
    # El DELETE exitoso esta en la carpeta 99 (limpieza), una vez liberadas las dependencias.
])

# ----------------------------------------------------------------- 04 depositos
depositos = F("04 - Depositos", [
    R("DEP-01 GET /depositos (admin)", "GET", "/depositos", "A", checks=[("Es un listado", "Array.isArray(j)")]),
    R("DEP-02 GET /depositos como comercio -> 403", "GET", "/depositos", "C", codes=(403,)),
    R("DEP-03 GET /depositos/{id}", "GET", "/depositos/{{depositoId}}", "A"),
    R("DEP-04 GET /depositos/{id} inexistente -> 404", "GET", f"/depositos/{NOEXISTE}", "A", codes=(404,)),
    R("DEP-05 GET /depositos/me (deposito)", "GET", "/depositos/me", "D", checks=[("Id coincide", "String(j.id) === pm.collectionVariables.get('depositoId')")]),
    R("DEP-06 GET /depositos/me como admin -> 403", "GET", "/depositos/me", "A", codes=(403,)),
    R("DEP-07 GET /depositos/comercio/{id} (dueño)", "GET", "/depositos/comercio/{{comercioId}}", "C", checks=[("Es un listado", "Array.isArray(j) && j.length > 0")]),
    R("DEP-08 GET /depositos/comercio/{id} ajeno -> 403 (BOLA)", "GET", "/depositos/comercio/{{nuevoComercioId}}", "C", expect_js="[403, 404]"),
    R("DEP-09 POST /depositos (comercio) ok", "POST", "/depositos", "C", {
        "email": "qa.dep.{{runId}}@test.com", "password": "Password123!", "nombre": "QA", "apellido": "Deposito",
        "dni": "{{dniNuevo}}2", "telefono": "+54 11 4000-6666",
        "nombreDeposito": "Deposito QA {{runId}}", "direccionDeposito": "Av. Warnes 650, CABA"}, (201,),
      save=[("depositoNuevoId", "j.id")]),
    R("DEP-10 POST /depositos email duplicado -> 409", "POST", "/depositos", "C", {
        "email": "qa.dep.{{runId}}@test.com", "password": "Password123!", "nombre": "QA", "apellido": "Dup",
        "dni": "{{dniNuevo}}3", "telefono": "1", "nombreDeposito": "Dup", "direccionDeposito": "X 1"}, (409,)),
    R("DEP-11 POST /depositos sin campos obligatorios -> 400", "POST", "/depositos", "C", {"email": "x@x.com"}, (400,)),
    R("DEP-12 POST /depositos como admin -> 403", "POST", "/depositos", "A", {
        "email": "qa.dep.admin.{{runId}}@test.com", "password": "Password123!", "nombre": "QA", "apellido": "X",
        "dni": "4", "telefono": "1", "nombreDeposito": "X", "direccionDeposito": "X"}, (403,)),
    R("DEP-13 PUT /depositos/{id} (admin) ok", "PUT", "/depositos/{{depositoNuevoId}}", "A",
      {"nombre": "Deposito QA Editado", "direccion": "Av. Warnes 700, CABA"}, (200,),
      checks=[("Nombre actualizado", "j.nombre === 'Deposito QA Editado'")]),
    R("DEP-14 PUT /depositos/{id} de otro deposito -> 403", "PUT", "/depositos/{{depositoNuevoId}}", "D",
      {"nombre": "Hack", "direccion": "X"}, (403,)),
    R("DEP-15 PUT /depositos/{id} inexistente -> 404", "PUT", f"/depositos/{NOEXISTE}", "A", {"nombre": "X", "direccion": "X"}, (404,)),
    R("DEP-16 PATCH /depositos/asociar (admin)", "PATCH", "/depositos/asociar", "A",
      {"depositoId": "#depositoNuevoId", "comercioId": "#comercioId"}, (200, 204, 409),
      desc="TOLERANTE: 409 si el deposito ya esta asociado a ese comercio."),
    R("DEP-17 PATCH /depositos/asociar sin ids -> 400", "PATCH", "/depositos/asociar", "A", {}, (400,)),
    R("DEP-18 PATCH /depositos/asociar como comercio -> 403", "PATCH", "/depositos/asociar", "C",
      {"depositoId": "#depositoNuevoId", "comercioId": "#comercioId"}, (403,)),
    R("DEP-19 DELETE /depositos/{id} como comercio -> 403", "DELETE", "/depositos/{{depositoNuevoId}}", "C", codes=(403,)),
    R("DEP-20 DELETE /depositos/{id} inexistente -> 404", "DELETE", f"/depositos/{NOEXISTE}", "A", codes=(404,)),
    # DELETE exitoso en carpeta 99.
])

# ----------------------------------------------------------------- 05 productos
productos = F("05 - Productos", [
    R("PRO-01 GET /productos", "GET", "/productos", "C", checks=[("Es un listado", "Array.isArray(j)")]),
    R("PRO-02 GET /productos sin token -> 401", "GET", "/productos", None, codes=(401,)),
    R("PRO-03 GET /productos con filtros", "GET", "/productos", "C", query={"estado": "ACTIVO", "categoria": "Calzado", "buscar": "Zapat"},
      checks=[("Es un listado", "Array.isArray(j)")]),
    R("PRO-04 GET /productos con estado invalido -> 400", "GET", "/productos", "C", query={"estado": "INVALIDO"}, codes=(400,)),
    R("PRO-05 GET /productos/comercio/{id}", "GET", "/productos/comercio/{{comercioId}}", "C", checks=[("Hay productos", "j.length > 0")]),
    R("PRO-06 GET /productos/comercio/{id} como repartidor -> 403", "GET", "/productos/comercio/{{comercioId}}", "R", codes=(403,)),
    R("PRO-07 GET /productos/{id}", "GET", "/productos/{{productoId}}", "C"),
    R("PRO-08 GET /productos/{id} inexistente -> 404", "GET", f"/productos/{NOEXISTE}", "C", codes=(404,)),
    R("PRO-09 POST /productos ok", "POST", "/productos", "C", {
        "sku": "QA-{{runId}}", "nombre": "Producto QA", "descripcion": "Creado por Newman", "categoria": "QA",
        "comercioId": "#comercioId"}, (201,), checks=[("Estado ACTIVO", "j.estado === 'ACTIVO'")], save=[("productoNuevoId", "j.id")]),
    R("PRO-10 POST /productos SKU duplicado -> 409", "POST", "/productos", "C", {
        "sku": "QA-{{runId}}", "nombre": "Dup", "descripcion": "Dup", "categoria": "QA", "comercioId": "#comercioId"}, (409, 400)),
    R("PRO-11 POST /productos como deposito -> 403", "POST", "/productos", "D", {
        "sku": "QA-D-{{runId}}", "nombre": "X", "descripcion": "X", "categoria": "X", "comercioId": "#comercioId"}, (403,)),
    R("PRO-12 PUT /productos/{id} ok", "PUT", "/productos/{{productoNuevoId}}", "C",
      {"nombre": "Producto QA Editado", "descripcion": "Editado", "categoria": "QA"}, (200,),
      checks=[("Nombre actualizado", "j.nombre === 'Producto QA Editado'")]),
    R("PRO-13 PUT /productos/{id} inexistente -> 404", "PUT", f"/productos/{NOEXISTE}", "C", {"nombre": "X", "descripcion": "X", "categoria": "X"}, (404,)),
    R("PRO-14 PATCH desactivar ok", "PATCH", "/productos/{{productoNuevoId}}/desactivar", "C", codes=(200,), checks=[("Estado INACTIVO", "j.estado === 'INACTIVO'")]),
    R("PRO-15 PATCH activar ok", "PATCH", "/productos/{{productoNuevoId}}/activar", "C", codes=(200,), checks=[("Estado ACTIVO", "j.estado === 'ACTIVO'")]),
    R("PRO-16 PATCH desactivar inexistente -> 404", "PATCH", f"/productos/{NOEXISTE}/desactivar", "C", codes=(404,)),
    R("PRO-17 PATCH activar inexistente -> 404", "PATCH", f"/productos/{NOEXISTE}/activar", "C", codes=(404,)),
    R("PRO-18 GET /productos?buscar=<SQLi> sin 5xx ni stack trace", "GET", "/productos", "C", query={"buscar": "' OR 1=1 --"}, codes=(200, 400)),
])

# ----------------------------------------------------------------- 06 inventarios
inventarios = F("06 - Inventarios", [
    R("INV-01 GET /inventarios (admin)", "GET", "/inventarios", "A", checks=[("Es un listado", "Array.isArray(j)")]),
    R("INV-02 GET /inventarios como deposito -> 403", "GET", "/inventarios", "D", codes=(403,)),
    R("INV-03 GET /inventarios/comercio/{id}", "GET", "/inventarios/comercio/{{comercioId}}", "C"),
    R("INV-04 GET /inventarios/comercio/{id} ajeno -> 403/404 (BOLA)", "GET", "/inventarios/comercio/{{nuevoComercioId}}", "C", expect_js="[403, 404]"),
    R("INV-05 GET /inventarios/{id}", "GET", "/inventarios/{{inventarioId}}", "C"),
    R("INV-06 GET /inventarios/{id} inexistente -> 404", "GET", f"/inventarios/{NOEXISTE}", "A", codes=(404,)),
    R("INV-07 POST /inventarios (admin) para comercio nuevo", "POST", "/inventarios", "A", {"comercioId": "#nuevoComercioId"}, (201,),
      save=[("inventarioNuevoId", "j.id")]),
    R("INV-08 POST /inventarios duplicado para el mismo comercio -> 409", "POST", "/inventarios", "A", {"comercioId": "#nuevoComercioId"}, (409, 400)),
    R("INV-09 POST /inventarios sin token -> 401", "POST", "/inventarios", None, {"comercioId": "#comercioId"}, (401,)),
    R("INV-10 DELETE /inventarios/{id} de otro comercio -> 403", "DELETE", "/inventarios/{{inventarioNuevoId}}", "C", expect_js="[403, 404]"),
    R("INV-11 DELETE /inventarios/{id} inexistente -> 404", "DELETE", f"/inventarios/{NOEXISTE}", "A", codes=(404,)),
    # DELETE exitoso en carpeta 99.
])

# ----------------------------------------------------------------- 07 items
items = F("07 - Items de inventario", [
    R("ITM-01 GET /items-inventario (admin)", "GET", "/items-inventario", "A", checks=[("Es un listado", "Array.isArray(j)")]),
    R("ITM-02 GET /items-inventario como comercio -> 403", "GET", "/items-inventario", "C", codes=(403,)),
    R("ITM-03 GET /items-inventario/alertas-stock", "GET", "/items-inventario/alertas-stock", "C", checks=[("Es un listado", "Array.isArray(j)")]),
    R("ITM-04 GET /items-inventario/alertas-stock como repartidor -> 403", "GET", "/items-inventario/alertas-stock", "R", codes=(403,)),
    R("ITM-05 GET /items-inventario/{id}", "GET", "/items-inventario/{{itemId}}", "C"),
    R("ITM-06 GET /items-inventario/{id} inexistente -> 404", "GET", f"/items-inventario/{NOEXISTE}", "C", codes=(404,)),
    R("ITM-07 GET /items-inventario/inventario/{id}", "GET", "/items-inventario/inventario/{{inventarioId}}", "C", checks=[("Es un listado", "j.length > 0")]),
    R("ITM-08 GET /items-inventario/inventario/{id} inexistente -> 404", "GET", f"/items-inventario/inventario/{NOEXISTE}", "C", expect_js="[403, 404]"),
    R("ITM-09 GET /items-inventario/deposito/{id}", "GET", "/items-inventario/deposito/{{depositoId}}", "D", checks=[("Es un listado", "Array.isArray(j)")]),
    R("ITM-10 GET /items-inventario/deposito/{id} como repartidor -> 403", "GET", "/items-inventario/deposito/{{depositoId}}", "R", codes=(403,)),
    R("ITM-11 GET /items-inventario/producto/{id}", "GET", "/items-inventario/producto/{{productoId}}", "C", checks=[("Es un listado", "Array.isArray(j)")]),
    R("ITM-12 GET /items-inventario/producto/{id} inexistente -> lista vacia", "GET", f"/items-inventario/producto/{NOEXISTE}", "C",
      codes=(200, 403, 404), checks=[("Lista vacia (no hay items de ese producto)", "Array.isArray(j) && j.length === 0")],
      desc="El endpoint es un listado: para un producto sin items devuelve 200 con []."),
    R("ITM-13 POST /items-inventario ok", "POST", "/items-inventario", "C", {
        "inventarioId": "#inventarioId", "productoId": "#productoNuevoId", "depositoId": "#depositoId",
        "cantidad": 10, "stockMinimo": 2}, (201,), save=[("itemNuevoId", "j.id")],
      checks=[("Cantidad 10", "j.cantidad === 10")]),
    R("ITM-14 POST /items-inventario repetido acumula la cantidad (upsert)", "POST", "/items-inventario", "C", {
        "inventarioId": "#inventarioId", "productoId": "#productoNuevoId", "depositoId": "#depositoId",
        "cantidad": 5, "stockMinimo": 1}, (201,),
      checks=[("Mismo item con cantidad acumulada (10 + 5)", "j.cantidad === 15"),
              ("No crea un item nuevo", "String(j.id) === pm.collectionVariables.get('itemNuevoId')")],
      desc="El servicio hace alta-o-suma: si ya existe (inventario, producto, deposito) incrementa la cantidad."),
    R("ITM-15 POST /items-inventario cantidad negativa -> 400", "POST", "/items-inventario", "C", {
        "inventarioId": "#inventarioId", "productoId": "#productoId2", "depositoId": "#depositoId",
        "cantidad": -5, "stockMinimo": 1}, (400, 409)),
    R("ITM-16 POST /items-inventario sin token -> 401", "POST", "/items-inventario", None, {}, (401,)),
    R("ITM-17 PUT /items-inventario/{id}/cantidad ok", "PUT", "/items-inventario/{{itemNuevoId}}/cantidad", "C",
      query={"cantidad": 25}, codes=(200,), checks=[("Cantidad 25", "j.cantidad === 25")]),
    R("ITM-18 PUT /items-inventario/{id}/cantidad negativa -> 400", "PUT", "/items-inventario/{{itemNuevoId}}/cantidad", "C",
      query={"cantidad": -1}, codes=(400,)),
    R("ITM-19 PUT /items-inventario/{id}/cantidad inexistente -> 404", "PUT", f"/items-inventario/{NOEXISTE}/cantidad", "C",
      query={"cantidad": 1}, codes=(404,)),
    R("ITM-20 PATCH /items-inventario/{id}/stock-minimo ok", "PATCH", "/items-inventario/{{itemNuevoId}}/stock-minimo", "C",
      {"stockMinimo": 5}, (200,), checks=[("Stock minimo 5", "j.stockMinimo === 5")]),
    R("ITM-21 PATCH /items-inventario/{id}/stock-minimo inexistente -> 404", "PATCH", f"/items-inventario/{NOEXISTE}/stock-minimo", "C",
      {"stockMinimo": 5}, (404,)),
    R("ITM-22 PUT /items-inventario/{id} ok", "PUT", "/items-inventario/{{itemNuevoId}}", "C", {
        "inventarioId": "#inventarioId", "productoId": "#productoNuevoId", "depositoId": "#depositoId",
        "cantidad": 30, "stockMinimo": 5}, (200,)),
    R("ITM-23 PUT /items-inventario/{id} inexistente -> 404", "PUT", f"/items-inventario/{NOEXISTE}", "C", {
        "inventarioId": "#inventarioId", "productoId": "#productoNuevoId", "depositoId": "#depositoId",
        "cantidad": 1, "stockMinimo": 1}, (404,)),
    R("ITM-24 DELETE /items-inventario/{id} ok", "DELETE", "/items-inventario/{{itemNuevoId}}", "C", codes=(204,)),
    R("ITM-25 DELETE /items-inventario/{id} ya eliminado -> 404", "DELETE", "/items-inventario/{{itemNuevoId}}", "C", codes=(404,)),
])

# ----------------------------------------------------------------- 08 pedidos
PID = "{{pedidoId}}"
pedidos = F("08 - Pedidos (ciclo de vida, State y cotizacion)", [
    R("PED-01 POST /api/pedidos/cotizar ok", "POST", "/api/pedidos/cotizar", "C", pedido_body(2), (200,),
      checks=[("costoTotal numerico > 0", "typeof j.costoTotal === 'number' && j.costoTotal > 0"),
              ("Incluye distancia y moneda", "j.distanciaKm >= 0 && j.moneda")],
      save=[("costoCotizado", "j.costoTotal")]),
    R("PED-02 POST /api/pedidos/cotizar sin token -> 401", "POST", "/api/pedidos/cotizar", None, pedido_body(1), (401,)),
    R("PED-03 POST /api/pedidos/cotizar como repartidor -> 403", "POST", "/api/pedidos/cotizar", "R", pedido_body(1), (403,)),
    R("PED-04 POST /api/pedidos/cotizar cantidad 0 -> 400", "POST", "/api/pedidos/cotizar", "C", pedido_body(0), (400,)),
    R("PED-05 POST /api/pedidos ok (estado CREADO)", "POST", "/api/pedidos", "C", pedido_body(1), (201,),
      checks=[("Estado CREADO", "j.estado === 'CREADO'"), ("Tiene detalle", "j.detalles && j.detalles.length === 1"),
              ("Historial inicial", "Array.isArray(j.historial)")],
      save=[("pedidoId", "j.id"), ("costoEnvio", "j.costoEnvio")]),
    R("PED-06 POST /api/pedidos cantidad negativa -> 400", "POST", "/api/pedidos", "C", pedido_body(-1), (400,)),
    R("PED-07 POST /api/pedidos stock insuficiente -> 409", "POST", "/api/pedidos", "C", pedido_body(999999), (409,)),
    R("PED-08 POST /api/pedidos sin token -> 401", "POST", "/api/pedidos", None, pedido_body(1), (401,)),
    R("PED-09 POST /api/pedidos como repartidor -> 403", "POST", "/api/pedidos", "R", pedido_body(1), (403,)),
    R("PED-10 GET /api/pedidos (comercio)", "GET", "/api/pedidos", "C",
      checks=[("Incluye el pedido creado", "j.some(p => String(p.id) === pm.collectionVariables.get('pedidoId'))")]),
    R("PED-11 GET /api/pedidos sin token -> 401", "GET", "/api/pedidos", None, codes=(401,)),
    R("PED-12 GET /api/pedidos/{id}", "GET", f"/api/pedidos/{PID}", "C", checks=[("Estado CREADO", "j.estado === 'CREADO'")]),
    R("PED-13 GET /api/pedidos/{id} inexistente -> 404", "GET", f"/api/pedidos/{NOEXISTE}", "C", codes=(404,)),
    R("PED-14 GET /api/pedidos/{id} con id no numerico -> 400 sin stack trace", "GET", "/api/pedidos/abc", "C", codes=(400,)),
    R("PED-15 GET /api/pedidos/comercio/{id}", "GET", "/api/pedidos/comercio/{{comercioId}}", "C", checks=[("Es un listado", "j.length > 0")]),
    R("PED-16 GET /api/pedidos/comercio/{id} ajeno -> 403 (BOLA)", "GET", "/api/pedidos/comercio/{{nuevoComercioId}}", "C", expect_js="[403, 404]"),
    R("PED-17 GET /api/pedidos/estado/CREADO", "GET", "/api/pedidos/estado/CREADO", "C", checks=[("Todos CREADO", "j.every(p => p.estado === 'CREADO')")]),
    R("PED-18 GET /api/pedidos/estado/INVALIDO -> 400", "GET", "/api/pedidos/estado/INVALIDO", "C", codes=(400,)),
    R("PED-19 GET /api/pedidos/pendientes (admin)", "GET", "/api/pedidos/pendientes", "A", checks=[("Es un listado", "Array.isArray(j)")]),
    R("PED-20 GET /api/pedidos/pendientes como repartidor -> 403", "GET", "/api/pedidos/pendientes", "R", codes=(403,)),
    # --- State: transiciones validas e invalidas
    R("PED-21 PATCH listo-para-retirar como repartidor -> 403", "PATCH", f"/api/pedidos/{PID}/listo-para-retirar", "R", codes=(403,)),
    R("PED-22 PATCH retirar un pedido CREADO -> 409 (transicion invalida)", "PATCH", f"/api/pedidos/{PID}/retirar", "A", codes=(409,)),
    R("PED-23 PATCH entregar un pedido CREADO -> 409 (transicion invalida)", "PATCH", f"/api/pedidos/{PID}/entregar", "A", codes=(409,)),
    R("PED-24 PATCH iniciar-viaje un pedido CREADO -> 409 (transicion invalida)", "PATCH", f"/api/pedidos/{PID}/iniciar-viaje", "A", codes=(409,)),
    R("PED-25 PATCH con-transportista en envio LOGIRED -> 409", "PATCH", f"/api/pedidos/{PID}/con-transportista", "C", codes=(409,)),
    R("PED-26 PATCH enviado en envio LOGIRED -> 409", "PATCH", f"/api/pedidos/{PID}/enviado", "C", codes=(409,)),
    R("PED-27 PATCH listo-para-retirar ok", "PATCH", f"/api/pedidos/{PID}/listo-para-retirar", "C", codes=(200,),
      checks=[("Estado LISTO_PARA_RETIRAR", "j.estado === 'LISTO_PARA_RETIRAR'")]),
    R("PED-28 PATCH listo-para-retirar repetido -> 409", "PATCH", f"/api/pedidos/{PID}/listo-para-retirar", "C", codes=(409,)),
    R("PED-29 PATCH asignar/{repartidor} como comercio -> 403", "PATCH", f"/api/pedidos/{PID}/asignar/{{{{repartidorId}}}}", "C", codes=(403,)),
    R("PED-30 PATCH asignar/{repartidor} (admin)", "PATCH", f"/api/pedidos/{PID}/asignar/{{{{repartidorId}}}}", "A", codes=(200, 409),
      desc="TOLERANTE: 409 si el asignador automatico (JMS) ya asigno un repartidor antes."),
    R("PED-31 Pedido queda ASIGNADO (manual o automatico)", "GET", f"/api/pedidos/{PID}", "A", codes=(200,),
      checks=[("Estado ASIGNADO", "j.estado === 'ASIGNADO'"), ("Tiene repartidor", "j.repartidorId")]),
    R("PED-32 PATCH asignar a pedido inexistente -> 404", "PATCH", f"/api/pedidos/{NOEXISTE}/asignar/{{{{repartidorId}}}}", "A", codes=(404,)),
    R("PED-33 PATCH retirar como comercio -> 403", "PATCH", f"/api/pedidos/{PID}/retirar", "C", codes=(403,)),
    R("PED-34 PATCH retirar (admin) ok", "PATCH", f"/api/pedidos/{PID}/retirar", "A", codes=(200,), checks=[("Estado RETIRADO", "j.estado === 'RETIRADO'")]),
    R("PED-35 PATCH retirar repetido -> 409", "PATCH", f"/api/pedidos/{PID}/retirar", "A", codes=(409,)),
    R("PED-36 GET /api/pedidos/{id}/ruta", "GET", f"/api/pedidos/{PID}/ruta", "C", codes=(200,)),
    R("PED-37 GET /api/pedidos/{id}/ruta inexistente -> 404", "GET", f"/api/pedidos/{NOEXISTE}/ruta", "C", codes=(404,)),
    R("PED-38 GET /api/pedidos/{id}/ruta como repartidor -> 403", "GET", f"/api/pedidos/{PID}/ruta", "R", codes=(403,)),
    R("PED-39 PATCH iniciar-viaje (admin) ok", "PATCH", f"/api/pedidos/{PID}/iniciar-viaje", "A", codes=(200,), checks=[("Estado EN_CAMINO", "j.estado === 'EN_CAMINO'")]),
    R("PED-40 PATCH entregar (admin) ok", "PATCH", f"/api/pedidos/{PID}/entregar", "A", codes=(200,), checks=[("Estado ENTREGADO", "j.estado === 'ENTREGADO'")]),
    R("PED-41 PATCH entregar repetido -> 409", "PATCH", f"/api/pedidos/{PID}/entregar", "A", codes=(409,)),
    R("PED-42 DELETE cancelar un pedido ENTREGADO -> 409", "DELETE", f"/api/pedidos/{PID}/cancelar", "C", codes=(409,)),
    R("PED-43 Historial registra las transiciones", "GET", f"/api/pedidos/{PID}", "C", codes=(200,),
      checks=[("Historial con >= 4 entradas", "(j.historial || []).length >= 4")]),
    # --- cancelacion
    R("PED-44 POST /api/pedidos (para cancelar)", "POST", "/api/pedidos", "C", pedido_body(1), (201,), save=[("pedidoCancelarId", "j.id")]),
    R("PED-45 DELETE cancelar sin token -> 401", "DELETE", "/api/pedidos/{{pedidoCancelarId}}/cancelar", None, codes=(401,)),
    R("PED-46 DELETE cancelar como repartidor -> 403", "DELETE", "/api/pedidos/{{pedidoCancelarId}}/cancelar", "R", codes=(403,)),
    R("PED-47 DELETE cancelar ok (restituye stock)", "DELETE", "/api/pedidos/{{pedidoCancelarId}}/cancelar", "C", codes=(200, 204)),
    R("PED-48 Pedido queda CANCELADO", "GET", "/api/pedidos/{{pedidoCancelarId}}", "C", codes=(200,), checks=[("Estado CANCELADO", "j.estado === 'CANCELADO'")]),
    R("PED-49 DELETE cancelar repetido -> 409", "DELETE", "/api/pedidos/{{pedidoCancelarId}}/cancelar", "C", codes=(409,)),
    R("PED-50 DELETE cancelar inexistente -> 404", "DELETE", f"/api/pedidos/{NOEXISTE}/cancelar", "C", codes=(404,)),
    # --- envio externo (SOAP)
    R("PED-51 POST /api/pedidos EXTERNO (integracion SOAP)", "POST", "/api/pedidos", "C", pedido_body(1, tipo="EXTERNO"), (201,),
      checks=[("Tipo EXTERNO", "j.tipoEnvio === 'EXTERNO'"), ("Transportista asignado", "j.transportistaId || j.transportistaEmpresa")],
      save=[("pedidoExternoId", "j.id")],
      desc="Requiere el stack completo (transportista-legado). Un fallo aqui indica problema de integracion SOAP."),
    R("PED-52 PATCH con-transportista (externo)", "PATCH", "/api/pedidos/{{pedidoExternoId}}/con-transportista", "C", codes=(200, 409),
      desc="TOLERANTE: 409 si la asignacion del transportista ya dejo el pedido en CON_TRANSPORTISTA."),
    R("PED-53 PATCH enviado (externo) tras CON_TRANSPORTISTA", "PATCH", "/api/pedidos/{{pedidoExternoId}}/enviado", "C", codes=(200, 409)),
    R("PED-54 DELETE cancelar pedido externo (limpieza de stock)", "DELETE", "/api/pedidos/{{pedidoExternoId}}/cancelar", "C", codes=(200, 204, 409)),
])

# ----------------------------------------------------------------- 09 pagos
pagos = F("09 - Pagos", [
    R("PAG-01 GET /api/pagos/pendientes", "GET", "/api/pagos/pendientes", "C", checks=[("Es un listado", "Array.isArray(j)")]),
    R("PAG-02 GET /api/pagos/pendientes como admin -> 403", "GET", "/api/pagos/pendientes", "A", codes=(403,)),
    R("PAG-03 GET /api/pagos/pendientes sin token -> 401", "GET", "/api/pagos/pendientes", None, codes=(401,)),
    R("PAG-04 GET /api/pagos (historial)", "GET", "/api/pagos", "C", checks=[("Es un listado", "Array.isArray(j)")],
      save=[("pagoId", "(j.find(p => String(p.pedidoId) === pm.collectionVariables.get('pedidoId')) || j[0]).id")]),
    R("PAG-05 GET /api/pagos?estado=PENDIENTE", "GET", "/api/pagos", "C", query={"estado": "PENDIENTE"}, checks=[("Todos PENDIENTE", "j.every(p => p.estado === 'PENDIENTE')")]),
    R("PAG-06 GET /api/pagos?estado=INVALIDO -> 400", "GET", "/api/pagos", "C", query={"estado": "INVALIDO"}, codes=(400,)),
    R("PAG-07 GET /api/pagos/{id}", "GET", "/api/pagos/{{pagoId}}", "C"),
    R("PAG-08 GET /api/pagos/{id} inexistente -> 404", "GET", f"/api/pagos/{NOEXISTE}", "C", codes=(404,)),
    R("PAG-09 POST pagar sin metodoPago -> 400", "POST", "/api/pagos/{{pagoId}}/pagar", "C", {"monto": 100}, (400,)),
    R("PAG-10 POST pagar monto 0 -> 400", "POST", "/api/pagos/{{pagoId}}/pagar", "C",
      {"metodoPago": "TARJETA_CREDITO", "monto": 0, "numeroTarjeta": "4111111111111111", "titular": "QA", "vencimiento": "12/2030", "cvv": "123"}, (400,)),
    R("PAG-11 POST pagar con tarjeta invalida -> rechazado", "POST", "/api/pagos/{{pagoId}}/pagar", "C",
      {"metodoPago": "TARJETA_CREDITO", "monto": "#costoEnvio", "numeroTarjeta": "4111111111111112", "titular": "QA", "vencimiento": "12/2030", "cvv": "123"},
      (400, 422)),
    R("PAG-12 POST pagar con CBU invalido -> rechazado", "POST", "/api/pagos/{{pagoId}}/pagar", "C",
      {"metodoPago": "TRANSFERENCIA", "monto": "#costoEnvio", "cbu": "123"}, (400, 422)),
    R("PAG-13 POST pagar como admin -> 403", "POST", "/api/pagos/{{pagoId}}/pagar", "A",
      {"metodoPago": "TARJETA_CREDITO", "monto": 1, "numeroTarjeta": "4111111111111111", "titular": "QA", "vencimiento": "12/2030", "cvv": "123"}, (403,)),
    R("PAG-14 POST pagar pago inexistente -> 404", "POST", f"/api/pagos/{NOEXISTE}/pagar", "C",
      {"metodoPago": "TARJETA_CREDITO", "monto": 1, "numeroTarjeta": "4111111111111111", "titular": "QA", "vencimiento": "12/2030", "cvv": "123"}, (404,)),
    R("PAG-15 POST pagar ok (tarjeta de prueba)", "POST", "/api/pagos/{{pagoId}}/pagar", "C",
      {"metodoPago": "TARJETA_CREDITO", "monto": "#costoEnvio", "numeroTarjeta": "4111111111111111", "titular": "QA Newman", "vencimiento": "12/2030", "cvv": "123"},
      (200,), checks=[("Estado PAGADO", "j.estado === 'PAGADO'"), ("No devuelve numero de tarjeta ni CVV", "!JSON.stringify(j).includes('4111111111111111') && !('cvv' in j)")]),
    R("PAG-16 POST pagar un pago ya PAGADO -> 409", "POST", "/api/pagos/{{pagoId}}/pagar", "C",
      {"metodoPago": "TARJETA_CREDITO", "monto": "#costoEnvio", "numeroTarjeta": "4111111111111111", "titular": "QA", "vencimiento": "12/2030", "cvv": "123"},
      (409, 422)),
])

# ----------------------------------------------------------------- 10 repartidores
repartidores = F("10 - Repartidores (admin)", [
    R("REP-01 GET /repartidores", "GET", "/repartidores", "A", checks=[("Es un listado", "j.length > 0")]),
    R("REP-02 GET /repartidores como comercio -> 403", "GET", "/repartidores", "C", codes=(403,)),
    R("REP-03 GET /repartidores sin token -> 401", "GET", "/repartidores", None, codes=(401,)),
    R("REP-04 GET /repartidores/{id}", "GET", "/repartidores/{{repartidorId}}", "A"),
    R("REP-05 GET /repartidores/{id} inexistente -> 404", "GET", f"/repartidores/{NOEXISTE}", "A", codes=(404,)),
    R("REP-06 GET /repartidores/pedidos/asignables", "GET", "/repartidores/pedidos/asignables", "A", checks=[("Es un listado", "Array.isArray(j)")]),
    R("REP-07 GET /repartidores/pedidos/asignables como repartidor -> 403", "GET", "/repartidores/pedidos/asignables", "R", codes=(403,)),
    R("REP-00 Validar al repartidor #2 (queda DISPONIBLE y activo)", "PATCH", "/usuarios/admin/{{rep2UsuarioId}}/validar", "A", codes=(200,),
      checks=[("Estado VALIDADO", "j.estado === 'VALIDADO'")]),
    R("REP-08 POST /repartidores (usuario sin perfil)", "POST", "/repartidores", "A", {
        "usuarioId": "#usuarioParaPerfil", "patente": "{{patenteNueva3}}", "zona": "CABA", "vehiculo": "Moto"},
      expect_js='pm.collectionVariables.get("_sinDisponible") === "1" ? [409] : [201]',
      pre=('const d = pm.collectionVariables.get("repDisponibleUsuarioId");\n'
           'pm.collectionVariables.set("usuarioParaPerfil", d || pm.collectionVariables.get("repUsuarioId"));'),
      desc="Si hay un usuario REPARTIDOR validado sin perfil se espera 201. Si no hay, se usa uno que ya tiene perfil y se espera 409."),
    R("REP-09 POST /repartidores con usuario inexistente -> 404", "POST", "/repartidores", "A", {
        "usuarioId": int(NOEXISTE), "patente": "AB123CD", "zona": "CABA", "vehiculo": "Moto"}, (404, 400)),
    R("REP-10 POST /repartidores como comercio -> 403", "POST", "/repartidores", "C", {"usuarioId": 1}, (403,)),
    R("REP-11 PUT /repartidores/{id} ok", "PUT", "/repartidores/{{repNuevoId}}", "A",
      {"patente": "{{patenteNueva2}}", "zona": "Palermo", "vehiculo": "Moto QA"}, (200,)),
    R("REP-12 PUT /repartidores/{id} inexistente -> 404", "PUT", f"/repartidores/{NOEXISTE}", "A", {"patente": "AB123CD", "zona": "X", "vehiculo": "X"}, (404,)),
    R("REP-13 PATCH /repartidores/{id}/estado ok", "PATCH", "/repartidores/{{repNuevoId}}/estado", "A", {"estado": "NO_DISPONIBLE"}, (200,),
      checks=[("Estado NO_DISPONIBLE", "j.estado === 'NO_DISPONIBLE'")]),
    R("REP-14 PATCH /repartidores/{id}/estado invalido -> 400", "PATCH", "/repartidores/{{repNuevoId}}/estado", "A", {"estado": "VOLANDO"}, (400,)),
    R("REP-15 PATCH /repartidores/{id}/activar ok", "PATCH", "/repartidores/{{repNuevoId}}/activar", "A", codes=(200,),
      checks=[("Estado DISPONIBLE", "j.estado === 'DISPONIBLE'")]),
    R("REP-16 PATCH /repartidores/{id}/desactivar ok (queda fuera del reparto automatico)", "PATCH", "/repartidores/{{repNuevoId}}/desactivar", "A", codes=(200,),
      checks=[("Estado NO_DISPONIBLE", "j.estado === 'NO_DISPONIBLE'")]),
    R("REP-17 PATCH /repartidores/{id}/desactivar inexistente -> 404", "PATCH", f"/repartidores/{NOEXISTE}/desactivar", "A", codes=(404,)),
    R("REP-18 PATCH /repartidores/{id}/activar inexistente -> 404", "PATCH", f"/repartidores/{NOEXISTE}/activar", "A", codes=(404,)),
    R("REP-19 GET /repartidores/{id}/historial", "GET", "/repartidores/{{repartidorId}}/historial", "A", checks=[("Es un listado", "Array.isArray(j)")]),
    R("REP-20 GET /repartidores/{id}/historial inexistente -> 404", "GET", f"/repartidores/{NOEXISTE}/historial", "A", codes=(404,)),
    R("REP-21 GET /repartidores/usuarios-disponibles como comercio -> 403", "GET", "/repartidores/usuarios-disponibles", "C", codes=(403,)),
    # asignar manual por el endpoint de repartidores
    R("REP-22 Preparar pedido LISTO_PARA_RETIRAR", "POST", "/api/pedidos", "C", pedido_body(1), (201,), save=[("pedidoAsignarId", "j.id")]),
    R("REP-23 Marcar listo para retirar", "PATCH", "/api/pedidos/{{pedidoAsignarId}}/listo-para-retirar", "C", codes=(200,)),
    R("REP-24 POST /repartidores/{r}/pedidos/{p}/asignar", "POST", "/repartidores/{{repartidorId}}/pedidos/{{pedidoAsignarId}}/asignar", "A",
      codes=(200, 409), desc="TOLERANTE: 409 si el asignador automatico ya tomo el pedido o el repartidor tiene un pedido activo."),
    R("REP-25 POST asignar pedido inexistente -> 404", "POST", f"/repartidores/{{{{repartidorId}}}}/pedidos/{NOEXISTE}/asignar", "A", codes=(404,)),
    R("REP-26 POST asignar como comercio -> 403", "POST", "/repartidores/{{repartidorId}}/pedidos/{{pedidoAsignarId}}/asignar", "C", codes=(403,)),
    R("REP-27 Limpieza: cancelar pedido de asignacion", "DELETE", "/api/pedidos/{{pedidoAsignarId}}/cancelar", "C", codes=(200, 204, 409)),
])

# ----------------------------------------------------------------- 11 repartidor perfil
def exp_tomado(ok):
    return f'pm.collectionVariables.get("tomado") === "1" ? {ok} : [403, 409]'

repartidor_me = F("11 - Repartidor (perfil propio)", [
    R("RME-01 GET /repartidor/me", "GET", "/repartidor/me", "R", checks=[("Tiene estado", "j.estado")],
      save=[("miRepartidorId", "j.id")]),
    R("RME-02 GET /repartidor/me como admin -> 403", "GET", "/repartidor/me", "A", codes=(403,)),
    R("RME-03 GET /repartidor/me sin token -> 401", "GET", "/repartidor/me", None, codes=(401,)),
    R("RME-04 GET /repartidor/me/historial", "GET", "/repartidor/me/historial", "R", checks=[("Es un listado", "Array.isArray(j)")]),
    R("RME-05 GET /repartidor/me/historial como comercio -> 403", "GET", "/repartidor/me/historial", "C", codes=(403,)),
    R("RME-06 GET /repartidor/me/pedidos-disponibles", "GET", "/repartidor/me/pedidos-disponibles", "R", checks=[("Es un listado", "Array.isArray(j)")]),
    R("RME-07 GET /repartidor/me/pedidos-disponibles como comercio -> 403", "GET", "/repartidor/me/pedidos-disponibles", "C", codes=(403,)),
    R("RME-08 Preparar pedido para tomar", "POST", "/api/pedidos", "C", pedido_body(1), (201,), save=[("pedidoTomarId", "j.id")]),
    R("RME-09 Marcar listo para retirar", "PATCH", "/api/pedidos/{{pedidoTomarId}}/listo-para-retirar", "C", codes=(200,)),
    R("RME-10 PATCH tomar pedido como comercio -> 403", "PATCH", "/repartidor/me/pedidos/{{pedidoTomarId}}/tomar", "C", codes=(403,)),
    R("RME-11 PATCH tomar pedido inexistente -> 404", "PATCH", f"/repartidor/me/pedidos/{NOEXISTE}/tomar", "R", codes=(404,)),
    R("RME-12 PATCH tomar pedido", "PATCH", "/repartidor/me/pedidos/{{pedidoTomarId}}/tomar", "R", codes=(200, 409),
      js='pm.collectionVariables.set("tomado", pm.response.code === 200 ? "1" : "0");',
      desc="TOLERANTE: 409 si el asignador automatico lo tomo primero (carrera esperada)."),
    R("RME-12b Verificar a quien quedo asignado el pedido", "GET", "/api/pedidos/{{pedidoTomarId}}", "A", codes=(200,),
      js=('pm.collectionVariables.set("tomado", (ok2xx && j && String(j.repartidorId) === pm.collectionVariables.get("miRepartidorId")) ? "1" : "0");'),
      desc="Despues de tomar (o de perder la carrera con el asignador automatico) se consulta el pedido: "
           "si quedo asignado a este repartidor, los pasos siguientes deben dar 200; si no, 403/409."),
    R("RME-13 PATCH retirar", "PATCH", "/repartidor/me/pedidos/{{pedidoTomarId}}/retirar", "R",
      expect_js=exp_tomado("[200]"), desc="Si el pedido fue tomado: 200. Si no: no pertenece al repartidor (403/409)."),
    R("RME-14 PATCH retirar repetido -> 409", "PATCH", "/repartidor/me/pedidos/{{pedidoTomarId}}/retirar", "R", codes=(403, 409)),
    R("RME-15 PATCH iniciar-viaje", "PATCH", "/repartidor/me/pedidos/{{pedidoTomarId}}/iniciar-viaje", "R", expect_js=exp_tomado("[200]")),
    R("RME-16 GET /repartidor/me/ruta", "GET", "/repartidor/me/ruta", "R", codes=(200, 404),
      desc="TOLERANTE: 404 si el repartidor no tiene pedido activo."),
    R("RME-17 GET /repartidor/me/ruta como comercio -> 403", "GET", "/repartidor/me/ruta", "C", codes=(403,)),
    R("RME-18 PATCH entregar", "PATCH", "/repartidor/me/pedidos/{{pedidoTomarId}}/entregar", "R", expect_js=exp_tomado("[200]")),
    R("RME-19 PATCH entregar repetido -> 409", "PATCH", "/repartidor/me/pedidos/{{pedidoTomarId}}/entregar", "R", codes=(403, 409)),
    R("RME-20 PATCH entregar pedido inexistente -> 404", "PATCH", f"/repartidor/me/pedidos/{NOEXISTE}/entregar", "R", codes=(404,)),
    R("RME-21 PATCH retirar pedido inexistente -> 404", "PATCH", f"/repartidor/me/pedidos/{NOEXISTE}/retirar", "R", codes=(404,)),
    R("RME-22 PATCH iniciar-viaje pedido inexistente -> 404", "PATCH", f"/repartidor/me/pedidos/{NOEXISTE}/iniciar-viaje", "R", codes=(404,)),
    R("RME-23 GET /repartidor/me/pagos", "GET", "/repartidor/me/pagos", "R", checks=[("Es un listado", "Array.isArray(j)")]),
    R("RME-24 GET /repartidor/me/pagos como comercio -> 403", "GET", "/repartidor/me/pagos", "C", codes=(403,)),
])

# ----------------------------------------------------------------- 12 transportistas
transportistas = F("12 - Transportistas (admin)", [
    R("TRA-01 GET /transportistas", "GET", "/transportistas", "A", checks=[("Es un listado", "Array.isArray(j)")]),
    R("TRA-02 GET /transportistas como comercio -> 403", "GET", "/transportistas", "C", codes=(403,)),
    R("TRA-03 GET /transportistas sin token -> 401", "GET", "/transportistas", None, codes=(401,)),
    R("TRA-04 POST /transportistas ok", "POST", "/transportistas", "A", {"empresa": "Transporte QA {{runId}}"}, (201,),
      checks=[("Empresa creada", "j.empresa && j.empresa.indexOf('Transporte QA') === 0")], save=[("transportistaNuevoId", "j.id")]),
    R("TRA-05 POST /transportistas sin empresa -> 400", "POST", "/transportistas", "A", {}, (400,)),
    R("TRA-06 POST /transportistas como comercio -> 403", "POST", "/transportistas", "C", {"empresa": "Hack"}, (403,)),
    R("TRA-07 GET /transportistas/{id}", "GET", "/transportistas/{{transportistaNuevoId}}", "A"),
    R("TRA-08 GET /transportistas/{id} inexistente -> 404", "GET", f"/transportistas/{NOEXISTE}", "A", codes=(404,)),
    R("TRA-09 PUT /transportistas/{id} ok", "PUT", "/transportistas/{{transportistaNuevoId}}", "A", {"empresa": "Transporte QA Editado {{runId}}"}, (200,)),
    R("TRA-10 PUT /transportistas/{id} inexistente -> 404", "PUT", f"/transportistas/{NOEXISTE}", "A", {"empresa": "X"}, (404,)),
    R("TRA-11 PATCH /transportistas/{id}/estado ok", "PATCH", "/transportistas/{{transportistaNuevoId}}/estado", "A", {"estado": "NO_DISPONIBLE"}, (200,),
      checks=[("Estado NO_DISPONIBLE", "j.estado === 'NO_DISPONIBLE'")]),
    R("TRA-12 PATCH /transportistas/{id}/estado invalido -> 400", "PATCH", "/transportistas/{{transportistaNuevoId}}/estado", "A", {"estado": "VOLANDO"}, (400,)),
    R("TRA-13 PATCH /transportistas/{id}/activar ok", "PATCH", "/transportistas/{{transportistaNuevoId}}/activar", "A", codes=(200,)),
    R("TRA-14 PATCH /transportistas/{id}/desactivar ok", "PATCH", "/transportistas/{{transportistaNuevoId}}/desactivar", "A", codes=(200,)),
    R("TRA-15 PATCH /transportistas/{id}/activar inexistente -> 404", "PATCH", f"/transportistas/{NOEXISTE}/activar", "A", codes=(404,)),
    R("TRA-16 PATCH /transportistas/{id}/desactivar inexistente -> 404", "PATCH", f"/transportistas/{NOEXISTE}/desactivar", "A", codes=(404,)),
    R("TRA-17 PATCH /transportistas/{id}/estado inexistente -> 404", "PATCH", f"/transportistas/{NOEXISTE}/estado", "A", {"estado": "DISPONIBLE"}, (404,)),
])

# ----------------------------------------------------------------- 13 notificaciones
notificaciones = F("13 - Notificaciones", [
    R("NOT-01 GET /notificaciones", "GET", "/notificaciones", "C", checks=[("Es un listado", "Array.isArray(j)")],
      save=[("notificacionId", "(j[0] || {}).id")]),
    R("NOT-02 GET /notificaciones sin token -> 401", "GET", "/notificaciones", None, codes=(401,)),
    R("NOT-03 GET /notificaciones/no-leidas", "GET", "/notificaciones/no-leidas", "C",
      checks=[("Devuelve la cantidad de no leidas", "typeof j.cantidad === 'number' && j.cantidad >= 0")]),
    R("NOT-04 GET /notificaciones/no-leidas sin token -> 401", "GET", "/notificaciones/no-leidas", None, codes=(401,)),
    R("NOT-05 PATCH /notificaciones/{id}/leida", "PATCH", "/notificaciones/{{notificacionId}}/leida", "C",
      expect_js='pm.collectionVariables.get("notificacionId") ? [200, 204] : [404]',
      desc="Si el comercio no tiene notificaciones, la unica respuesta valida es 404."),
    R("NOT-06 PATCH /notificaciones/{id}/leida inexistente -> 404", "PATCH", f"/notificaciones/{NOEXISTE}/leida", "C", codes=(404,)),
    R("NOT-07 PATCH /notificaciones/{id}/leida sin token -> 401", "PATCH", "/notificaciones/1/leida", None, codes=(401,)),
])

# ----------------------------------------------------------------- 14 seguridad transversal
PRE_TAMPER = '''const t = pm.collectionVariables.get("tokenComercio") || "";
const p = t.split(".");
pm.collectionVariables.set("jwtFirmaAlterada", p.length === 3 ? p[0] + "." + p[1] + "." + p[2].split("").reverse().join("") : "a.b.c");'''
PRE_NONE = '''const t = pm.collectionVariables.get("tokenComercio") || "";
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString("base64").replace(/=+$/, "").replace(/\\+/g, "-").replace(/\\//g, "_");
let payload = {};
try { payload = JSON.parse(Buffer.from(t.split(".")[1].replace(/-/g, "+").replace(/_/g, "/"), "base64").toString()); } catch (e) {}
pm.collectionVariables.set("jwtAlgNone", b64({ alg: "none", typ: "JWT" }) + "." + b64(payload) + ".");'''

seguridad = F("14 - Seguridad transversal (SEC)", [
    R("SEC-01 Sin Authorization -> 401", "GET", "/api/pedidos", None, codes=(401,)),
    R("SEC-02 Token basura -> 401", "GET", "/api/pedidos", "basura.no.jwt", codes=(401,)),
    R("SEC-03 JWT con firma alterada -> 401", "GET", "/api/pedidos", "{{jwtFirmaAlterada}}", codes=(401,), pre=PRE_TAMPER),
    R("SEC-04 JWT con alg=none -> 401", "GET", "/api/pedidos", "{{jwtAlgNone}}", codes=(401,), pre=PRE_NONE),
    R("SEC-05 Esquema distinto de Bearer -> 401", "GET", "/api/pedidos", None, codes=(401,),
      headers={"Authorization": "Basic YWRtaW46YWRtaW4="}),
    R("SEC-06 BFLA: repartidor -> endpoint de admin -> 403", "GET", "/usuarios/admin/all", "R", codes=(403,)),
    R("SEC-07 BFLA: deposito -> crear producto -> 403", "POST", "/productos", "D",
      {"sku": "HACK-1", "nombre": "x", "descripcion": "x", "categoria": "x", "comercioId": "#comercioId"}, (403,)),
    R("SEC-08 BFLA: comercio -> asignar repartidor -> 403", "PATCH", "/api/pedidos/1/asignar/1", "C", codes=(403,)),
    R("SEC-09 BOLA: comercio pide pedidos de otro comercio -> 403/404", "GET", "/api/pedidos/comercio/{{nuevoComercioId}}", "C", expect_js="[403, 404]"),
    R("SEC-10 BOLA: comercio pide depositos de otro comercio -> 403/404", "GET", "/depositos/comercio/{{nuevoComercioId}}", "C", expect_js="[403, 404]"),
    R("SEC-11 Mass assignment en pedido (estado/costo ignorados)", "POST", "/api/pedidos", "C",
      pedido_body(1, extra={"estado": "ENTREGADO", "costoEnvio": 0, "repartidorId": 1}), (201, 400),
      checks=[("estado sigue en CREADO", "j.estado === 'CREADO'"), ("costoEnvio no fue pisado con 0", "j.costoEnvio > 0"),
              ("sin repartidor asignado por el cliente", "!j.repartidorId")],
      save=[("pedidoMassId", "j.id")]),
    R("SEC-12 Limpieza mass assignment: cancelar", "DELETE", "/api/pedidos/{{pedidoMassId}}/cancelar", "C", codes=(200, 204, 404, 409)),
    R("SEC-13 Mass assignment en registro (estado/rol de admin ignorados)", "POST", "/auth/register", None, {
        "rol": "COMERCIO", "estado": "VALIDADO", "email": "qa.mass.{{runId}}@test.com", "password": "Password123!",
        "nombre": "QA", "apellido": "Mass", "dni": "{{dniNuevo}}5", "telefono": "1", "nombreComercial": "Mass {{runId}}",
        "razonSocial": "Mass SA", "cuit": "27-{{dniNuevo}}5-1", "direccion": "X 1"}, (201, 400),
      checks=[("estado forzado ignorado: EN_EVALUACION", "j.estado === 'EN_EVALUACION'")]),
    R("SEC-14 XSS en campo de texto: no se ejecuta ni rompe", "POST", "/productos", "C", {
        "sku": "XSS-{{runId}}", "nombre": "<script>alert(1)</script>", "descripcion": "<img src=x onerror=alert(1)>",
        "categoria": "QA", "comercioId": "#comercioId"}, (201, 400),
      checks=[("Content-Type JSON (no HTML)", "true")],
      js='pm.test("Respuesta JSON, no HTML", function () { pm.expect(pm.response.headers.get("Content-Type") || "").to.include("json"); });'),
    R("SEC-15 SQLi en login no filtra datos ni da 5xx", "POST", "/auth/login", None, {"email": "admin@da2back.com' --", "password": "x"}, (401, 400)),
    R("SEC-16 Header X-Content-Type-Options presente", "GET", "/usuarios/me", "C", codes=(200,),
      js='pm.test("X-Content-Type-Options: nosniff", function () { pm.expect(pm.response.headers.get("X-Content-Type-Options")).to.eql("nosniff"); });'),
    R("SEC-17 Error 404 sin stack trace ni datos internos", "GET", f"/api/pedidos/{NOEXISTE}", "C", codes=(404,)),
    R("SEC-18 Ruta inexistente exige autenticacion/rol (no revela existencia)", "GET", "/ruta/que/no/existe", None, codes=(401, 403, 404)),
])

# ----------------------------------------------------------------- 99 limpieza
limpieza = F("99 - Limpieza (DELETE exitosos)", [
    R("CLN-01 DELETE /inventarios/{id} ok (admin)", "DELETE", "/inventarios/{{inventarioNuevoId}}", "A", codes=(204,)),
    R("CLN-02 DELETE /depositos/{id} ok (admin)", "DELETE", "/depositos/{{depositoNuevoId}}", "A", codes=(204,)),
    R("CLN-03 DELETE /comercios/{id} ok (admin)", "DELETE", "/comercios/{{nuevoComercioId}}", "A", codes=(204,)),
    R("CLN-04 GET /comercios/{id} eliminado -> 404", "GET", "/comercios/{{nuevoComercioId}}", "A", codes=(404,)),
    R("CLN-05 DELETE /comercios/{id} ya eliminado -> 404", "DELETE", "/comercios/{{nuevoComercioId}}", "A", codes=(404,)),
    R("CLN-06 Desactivar transportista de prueba", "PATCH", "/transportistas/{{transportistaNuevoId}}/desactivar", "A", codes=(200,)),
])

# ----------------------------------------------------------------- coleccion
COLLECTION_PRE = [
    "// Datos unicos por corrida (idempotente entre ejecuciones).",
    "if (!pm.collectionVariables.get('runId')) {",
    "  const id = String(Date.now());",
    "  pm.collectionVariables.set('runId', id);",
    "  pm.collectionVariables.set('dniNuevo', id.slice(-7));",
    "  pm.collectionVariables.set('cuitNuevo', '20-' + id.slice(-8) + '-3');",
    "  const L = () => String.fromCharCode(65 + Math.floor(Math.random() * 26));",
    "  const P = () => L() + L() + L() + String(100 + Math.floor(Math.random() * 900));",
    "  pm.collectionVariables.set('patenteNueva', P());",
    "  pm.collectionVariables.set('patenteNueva2', P());",
    "  pm.collectionVariables.set('patenteNueva3', P());",
    "  pm.collectionVariables.set('patenteNueva4', P());",
    "}",
]
COLLECTION_TEST = [
    "// Regla transversal (SEC): ninguna respuesta de error puede filtrar stack traces ni clases internas.",
    "if (pm.response.code >= 400) {",
    "  const t = pm.response.text() || '';",
    "  pm.test('Error sin stack trace ni clases internas', function () {",
    "    pm.expect(t).to.not.match(/\\bat [a-z]+(\\.[A-Za-z0-9_$]+)+\\(|Exception in thread|org\\.springframework|com\\.example\\.DA2Back|java\\.lang\\./);",
    "  });",
    "}",
]

VARS = {
    "baseUrl": "http://localhost:8081",
    "passwordSeed": "admin123",
    "emailAdmin": "admin@da2back.com",
    "emailComercio": "urbanshoes@da2back.com",
    "emailRepartidor": "repartidor@da2back.com",
    "emailDeposito": "deposito.central@da2back.com",
}

# ----------------------------------------------------------------- fusion con la coleccion del equipo
# Casos que ya cubre la coleccion del equipo (carpetas 01-07): se omiten aca para no duplicar.
DUPLICADOS = ("AUTH-10", "AUTH-11", "AUTH-12", "AUTH-13", "AUTH-14", "AUTH-17", "AUTH-18",
              "SEC-01", "SEC-02", "SEC-04", "SEC-09", "SEC-14", "SEC-15")

RENOMBRE = {
    "00 - Setup (login y descubrimiento de ids)": "08 - API completa: setup (ids y tokens)",
    "01 - Auth": "09 - API completa: registro y errores de sesion",
    "02 - Usuarios": "10 - API completa: usuarios (State)",
    "03 - Comercios": "11 - API completa: comercios",
    "04 - Depositos": "12 - API completa: depositos",
    "05 - Productos": "13 - API completa: productos",
    "06 - Inventarios": "14 - API completa: inventarios",
    "07 - Items de inventario": "15 - API completa: items de inventario",
    "08 - Pedidos (ciclo de vida, State y cotizacion)": "16 - API completa: pedidos (State, cotizacion, SOAP)",
    "09 - Pagos": "17 - API completa: pagos",
    "10 - Repartidores (admin)": "18 - API completa: repartidores (admin)",
    "11 - Repartidor (perfil propio)": "19 - API completa: repartidor (perfil propio)",
    "12 - Transportistas (admin)": "20 - API completa: transportistas",
    "13 - Notificaciones": "21 - API completa: notificaciones",
    "14 - Seguridad transversal (SEC)": "22 - API completa: seguridad transversal",
    "99 - Limpieza (DELETE exitosos)": "99 - API completa: limpieza (DELETE exitosos)",
}


def sin_duplicados(carpeta):
    carpeta = dict(carpeta)
    carpeta["item"] = [i for i in carpeta["item"] if not i["name"].startswith(DUPLICADOS)]
    carpeta["name"] = RENOMBRE.get(carpeta["name"], carpeta["name"])
    return carpeta


def contar(nodo):
    return sum(contar(i) if "item" in i else 1 for i in nodo["item"])


if __name__ == "__main__":
    aqui = os.path.dirname(os.path.abspath(__file__))
    with open(os.path.join(aqui, "origen", "logired.postman_collection.json"), encoding="utf-8") as fh:
        base = json.load(fh)
    nuevas = [setup, auth, usuarios, comercios, depositos, productos, inventarios, items,
              pedidos, pagos, repartidores, repartidor_me, transportistas, notificaciones, seguridad, limpieza]

    base["info"]["description"] = (
        "Coleccion unica de API para Newman (criterio Eje B: todos los endpoints con al menos un caso de exito y uno de error).\n\n"
        "Carpetas 01-07: seguridad y humo (fuerza bruta 429, tokens, autorizacion, inyeccion, CORS, flujo de comercio).\n"
        "Carpetas 08-99: cobertura completa de los 102 endpoints (CRUD, State 409, pagos, SOAP, repartidor, transportistas) "
        "y limpieza final.\n\n"
        "Requisitos: stack levantado con perfil dev (cuentas sembradas, clave admin123).\n"
        "Ejecucion: newman run postman/logired.postman_collection.json --env-var baseUrl=http://localhost:8081\n"
        "Ejecutar la coleccion completa y en orden: las carpetas comparten variables."
    )
    base["item"] = base["item"] + [sin_duplicados(f) for f in nuevas]
    base["event"] = (base.get("event") or []) + [
        {"listen": "prerequest", "script": {"type": "text/javascript", "exec": COLLECTION_PRE}},
        {"listen": "test", "script": {"type": "text/javascript", "exec": COLLECTION_TEST}},
    ]
    existentes = {v["key"] for v in base.get("variable", [])}
    base["variable"] = base.get("variable", []) + [{"key": k, "value": v} for k, v in VARS.items() if k not in existentes]

    destino = os.path.join(aqui, "logired.postman_collection.json")
    with open(destino, "w", encoding="utf-8") as fh:
        json.dump(base, fh, ensure_ascii=False, indent=2)
        fh.write("\n")
    print(f"OK {destino}: {contar(base)} requests en {len(base['item'])} carpetas")
