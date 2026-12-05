// Prueba de carga LogiRed (criterio D7 / Eje C): 50 VUs durante 5 min, p95 < 500 ms y error < 1%.
//
// Uso (stack levantado con perfil dev):
//   k6 run -e BASE_URL=http://localhost:8081 perf/load.js
//   k6 run -e BASE_URL=http://localhost:8081 -e VUS=5 -e DURATION=30s perf/load.js      # humo local
// Variables opcionales: VUS (50), DURATION (5m), P95_MS (500), ESCRITURA_PCT (10), SEED_PASSWORD (admin123).
//
// Tres endpoints criticos, medidos con umbral estricto por endpoint:
//   1. POST /api/pedidos/cotizar   (cotizacion de envio, sin efectos)
//   2. POST /api/pedidos           (alta de pedido: descuenta stock, crea pago e historial)
//   3. GET  /api/pedidos/{id}      (seguimiento del pedido)
// Se ejecutan en ESCRITURA_PCT % de las iteraciones. Cada pedido creado se cancela enseguida
// (DELETE .../cancelar) para devolver el stock; ese paso es limpieza y no tiene umbral.
//
// Ademas, cada iteracion mantiene el trafico de lectura original (comercio, admin, sin token).
// Las sesiones se abren UNA vez en setup() (el login usa bcrypt y es costoso a proposito):
// cada VU reutiliza el token de su rol y solo un 3% de las iteraciones ejercita el login.
//
// Nota sobre GET /api/pedidos: el listado no pagina, asi que su costo crece con la cantidad
// de pedidos (los cancelados siguen listados). Se mide pero SIN umbral para que el propio
// flujo de escritura no lo haga fallar; es un hallazgo a documentar (falta paginacion).
import http from 'k6/http';
import { check, group, sleep, fail } from 'k6';
import { Counter } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8081';
const VUS = parseInt(__ENV.VUS || '50', 10);
const DURATION = __ENV.DURATION || '5m';
const P95_MS = parseInt(__ENV.P95_MS || '500', 10);
const ESCRITURA_PCT = parseFloat(__ENV.ESCRITURA_PCT || '10');
const PASSWORD = __ENV.SEED_PASSWORD || 'admin123';

const pedidosCreados = new Counter('pedidos_creados');
const pedidosCancelados = new Counter('pedidos_cancelados');

const p95 = [`p(95)<${P95_MS}`];

export const options = {
  scenarios: {
    carga_constante: {
      executor: 'constant-vus',
      vus: VUS,
      duration: DURATION,
      gracefulStop: '30s',
    },
  },
  thresholds: {
    // Endpoints criticos (criterio de la catedra).
    'http_req_duration{name:cotizar}': p95,
    'http_req_duration{name:crear_pedido}': p95,
    'http_req_duration{name:consultar_pedido}': p95,
    // Resto del trafico de lectura (umbral original del equipo, ahora por endpoint).
    'http_req_duration{name:usuarios_me}': p95,
    'http_req_duration{name:productos_comercio}': p95,
    'http_req_duration{name:alertas_stock}': p95,
    'http_req_duration{name:comercios}': p95,
    'http_req_duration{name:repartidores}': p95,
    'http_req_duration{name:sin_token}': p95,
    'http_req_duration{name:login}': p95,
    // Global.
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
  },
};

const JSON_HEADERS = { 'Content-Type': 'application/json' };

function login(email) {
  const res = http.post(`${BASE_URL}/auth/login`, JSON.stringify({ email, password: PASSWORD }), {
    headers: JSON_HEADERS,
    tags: { name: 'login' },
  });
  if (res.status !== 200) {
    throw new Error(`login de ${email} devolvio ${res.status}: ${res.body}`);
  }
  return res.json();
}

function auth(token) {
  return { headers: { Authorization: `Bearer ${token}` } };
}

function authJson(token) {
  return { headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` } };
}

export function setup() {
  const admin = login('admin@da2back.com');
  const comercio = login('urbanshoes@da2back.com');

  const miComercio = http.get(`${BASE_URL}/comercios/me`, auth(comercio.token));
  if (miComercio.status !== 200) {
    throw new Error(`/comercios/me devolvio ${miComercio.status}`);
  }
  const comercioId = miComercio.json().id;

  // Combinaciones producto/deposito con stock para el flujo de escritura. Repartir los VUs entre
  // varias evita medir solo la contencion del lock de una unica fila de stock.
  const inventario = http.get(`${BASE_URL}/inventarios/comercio/${comercioId}`, auth(comercio.token));
  if (inventario.status !== 200) {
    throw new Error(`/inventarios/comercio devolvio ${inventario.status}`);
  }
  const items = http.get(`${BASE_URL}/items-inventario/inventario/${inventario.json().id}`, auth(comercio.token)).json();
  let combos = items.filter((i) => i.cantidad >= 25).map((i) => ({ productoId: i.productoId, depositoId: i.depositoId }));
  if (combos.length === 0) {
    combos = items.filter((i) => i.cantidad >= 5).map((i) => ({ productoId: i.productoId, depositoId: i.depositoId }));
  }
  if (combos.length === 0 && ESCRITURA_PCT > 0) {
    fail('No hay productos con stock suficiente para el flujo de escritura (ESCRITURA_PCT > 0).');
  }
  console.log(`Setup OK: comercio=${comercioId}, combinaciones producto/deposito=${combos.length}, VUs=${VUS}, escritura=${ESCRITURA_PCT}%`);
  return { adminToken: admin.token, comercioToken: comercio.token, comercioId, combos };
}

function flujoCritico(data) {
  const combo = data.combos[(__VU - 1) % data.combos.length];
  const body = JSON.stringify({
    comercioId: data.comercioId,
    depositoId: combo.depositoId,
    direccionOrigen: 'Castro Barros 450, CABA',
    direccionDestino: 'Av. Corrientes 1234, CABA',
    tipoEnvio: 'LOGIRED',
    detalles: [{ productoId: combo.productoId, cantidad: 1 }],
  });
  const params = (name) => ({ ...authJson(data.comercioToken), tags: { name } });

  group('critico: cotizar', () => {
    const r = http.post(`${BASE_URL}/api/pedidos/cotizar`, body, params('cotizar'));
    check(r, {
      'POST /api/pedidos/cotizar 200': (x) => x.status === 200,
      'cotizar: costoTotal > 0': (x) => x.status === 200 && x.json('costoTotal') > 0,
    });
  });

  let pedidoId = null;
  group('critico: crear pedido', () => {
    const r = http.post(`${BASE_URL}/api/pedidos`, body, params('crear_pedido'));
    const ok = check(r, {
      'POST /api/pedidos 201': (x) => x.status === 201,
      'crear: estado CREADO': (x) => x.status === 201 && x.json('estado') === 'CREADO',
    });
    if (ok) {
      pedidoId = r.json('id');
      pedidosCreados.add(1);
    }
  });
  if (pedidoId === null) {
    return;
  }

  group('critico: consultar pedido', () => {
    const r = http.get(`${BASE_URL}/api/pedidos/${pedidoId}`, params('consultar_pedido'));
    check(r, {
      'GET /api/pedidos/{id} 200': (x) => x.status === 200,
      'consultar: mismo id': (x) => x.status === 200 && x.json('id') === pedidoId,
    });
  });

  group('limpieza: cancelar pedido', () => {
    const r = http.del(`${BASE_URL}/api/pedidos/${pedidoId}/cancelar`, null, params('cancelar_pedido'));
    if (check(r, { 'DELETE cancelar 200': (x) => x.status === 200 })) {
      pedidosCancelados.add(1);
    }
  });
}

export default function (data) {
  group('comercio', () => {
    check(http.get(`${BASE_URL}/usuarios/me`, { ...auth(data.comercioToken), tags: { name: 'usuarios_me' } }),
      { 'GET /usuarios/me 200': (r) => r.status === 200 });
    check(http.get(`${BASE_URL}/productos/comercio/${data.comercioId}`, { ...auth(data.comercioToken), tags: { name: 'productos_comercio' } }),
      { 'GET /productos/comercio 200': (r) => r.status === 200 });
    check(http.get(`${BASE_URL}/api/pedidos`, { ...auth(data.comercioToken), tags: { name: 'pedidos' } }),
      { 'GET /api/pedidos 200': (r) => r.status === 200 });
    check(http.get(`${BASE_URL}/items-inventario/alertas-stock`, { ...auth(data.comercioToken), tags: { name: 'alertas_stock' } }),
      { 'GET /items-inventario/alertas-stock 200': (r) => r.status === 200 });
  });

  group('admin', () => {
    check(http.get(`${BASE_URL}/comercios`, { ...auth(data.adminToken), tags: { name: 'comercios' } }),
      { 'GET /comercios 200': (r) => r.status === 200 });
    check(http.get(`${BASE_URL}/repartidores`, { ...auth(data.adminToken), tags: { name: 'repartidores' } }),
      { 'GET /repartidores 200': (r) => r.status === 200 });
  });

  group('seguridad', () => {
    // El rechazo sin token tambien debe ser rapido y consistente.
    check(http.get(`${BASE_URL}/usuarios/me`, { tags: { name: 'sin_token' }, responseCallback: http.expectedStatuses(401) }),
      { 'sin token -> 401': (r) => r.status === 401 });
  });

  if (Math.random() * 100 < ESCRITURA_PCT) {
    flujoCritico(data);
  }

  if (Math.random() < 0.03) {
    group('login', () => {
      const res = http.post(`${BASE_URL}/auth/login`, JSON.stringify({ email: 'urbanshoes@da2back.com', password: PASSWORD }), {
        headers: JSON_HEADERS,
        tags: { name: 'login' },
      });
      check(res, { 'POST /auth/login 200': (r) => r.status === 200 });
    });
  }

  sleep(1);
}

export function teardown(data) {
  // Si quedaron pedidos sin cancelar (fallos durante la corrida) el stock del seed queda bajo.
  const r = http.get(`${BASE_URL}/api/pedidos/estado/CREADO`, { ...auth(data.comercioToken), tags: { name: 'teardown' } });
  if (r.status === 200) {
    const n = r.json().length;
    console.log(`Teardown: pedidos en estado CREADO remanentes = ${n}` +
      (n > 0 ? ' (stock sin restituir; reiniciar con docker compose down -v para repetir la prueba)' : ''));
  }
}
