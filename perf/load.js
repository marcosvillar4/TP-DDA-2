// Prueba de carga LogiRed (criterio D7): 50 VUs durante 5 min, p95 < 500 ms.
//
// Uso (stack levantado):
//   k6 run -e BASE_URL=http://localhost:8081 perf/load.js
// Variables opcionales: VUS (50), DURATION (5m), P95_MS (500).
//
// Las sesiones se abren UNA vez en setup() (el login usa bcrypt y es costoso a proposito):
// cada VU reutiliza el token de su rol y solo un 3% de las iteraciones ejercita el login.
// Solo se hacen lecturas: no altera stock ni pedidos de la base sembrada.
import http from 'k6/http';
import { check, group, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8081';
const VUS = parseInt(__ENV.VUS || '50', 10);
const DURATION = __ENV.DURATION || '5m';
const P95_MS = parseInt(__ENV.P95_MS || '500', 10);
const PASSWORD = __ENV.SEED_PASSWORD || 'admin123';

export const options = {
  scenarios: {
    carga_constante: {
      executor: 'constant-vus',
      vus: VUS,
      duration: DURATION,
    },
  },
  thresholds: {
    http_req_duration: [`p(95)<${P95_MS}`],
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

export function setup() {
  const admin = login('admin@da2back.com');
  const comercio = login('urbanshoes@da2back.com');

  const miComercio = http.get(`${BASE_URL}/comercios/me`, auth(comercio.token));
  if (miComercio.status !== 200) {
    throw new Error(`/comercios/me devolvio ${miComercio.status}`);
  }
  return { adminToken: admin.token, comercioToken: comercio.token, comercioId: miComercio.json().id };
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
