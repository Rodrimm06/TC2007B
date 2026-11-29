#!/usr/bin/env bash
# Levanta todo el backend (API, Postgres, exporter, Prometheus, Grafana y tunel de Cloudflare)
# desde cero y hace las pruebas de RNF-04 / exporter / CF-Connecting-IP / /metrics.
#
# Uso (dentro de la carpeta backend):
#   bash levantar.sh          -> pregunta antes de borrar la base
#   bash levantar.sh -y       -> no pregunta
# Si docker pide sudo:  sudo bash levantar.sh
set -uo pipefail
cd "$(dirname "$0")"

VERDE=$'\e[32m'; ROJO=$'\e[31m'; AMARILLO=$'\e[33m'; NORMAL=$'\e[0m'
ok()    { echo "${VERDE}[OK]${NORMAL} $*"; }
falla() { echo "${ROJO}[FALLA]${NORMAL} $*"; FALLAS=$((FALLAS+1)); }
info()  { echo "${AMARILLO}==>${NORMAL} $*"; }
FALLAS=0

# --- docker compose (plugin nuevo) o docker-compose (viejo) ---
if docker compose version >/dev/null 2>&1; then DC="docker compose"
elif command -v docker-compose >/dev/null 2>&1; then DC="docker-compose"
else echo "No encuentro docker compose. Instala Docker y el plugin compose."; exit 1; fi
if ! docker info >/dev/null 2>&1; then
	echo "No puedo hablar con Docker. Prueba:  sudo bash levantar.sh"; exit 1
fi

# --- revisar .env ---
[ -f .env ] || { echo "Falta el archivo .env (copia .env.example a .env y llenalo)"; exit 1; }
valor() { grep -E "^$1=" .env | tail -1 | cut -d= -f2-; }
for v in DB_NAME USER_NAME USER_PASSWORD EXPORTER_PASSWORD JWT_SECRET API_KEY GRAFANA_ADMIN_PASSWORD; do
	[ -n "$(valor $v)" ] || { echo "En .env falta el valor de $v"; exit 1; }
done
DB_NAME=$(valor DB_NAME); USER_NAME=$(valor USER_NAME)

# --- desde cero: los scripts de init (schema, seed, 03-exporter.sh) solo corren con la base nueva ---
if [ "${1:-}" != "-y" ]; then
	read -r -p "Esto BORRA la base de datos actual (se vuelve a cargar el seed). ¿Continuar? [s/N] " r
	[[ "$r" =~ ^[sSyY]$ ]] || { echo "Cancelado."; exit 0; }
fi
info "Bajando contenedores y volumenes anteriores"
$DC down -v --remove-orphans
info "Construyendo y levantando (la primera vez tarda unos minutos)"
$DC up -d --build || { echo "Fallo docker compose up"; exit 1; }

# --- esperar a la API ---
info "Esperando a la API"
for i in $(seq 1 60); do
	curl -fsS -o /dev/null http://127.0.0.1:8000/ 2>/dev/null && break
	sleep 2
done
curl -fsS -o /dev/null http://127.0.0.1:8000/ && ok "API responde en 127.0.0.1:8000" || falla "La API no responde (docker logs fastapi-api)"

# --- URL del quick tunnel ---
info "Esperando la URL de Cloudflare"
URL=""
for i in $(seq 1 45); do
	URL=$(docker logs cloudflared 2>&1 | grep -oE 'https://[a-z0-9-]+\.trycloudflare\.com' | tail -1)
	[ -n "$URL" ] && break
	sleep 2
done
if [ -z "$URL" ]; then
	falla "cloudflared no dio URL. Ultimas lineas del log:"
	docker logs --tail 15 cloudflared 2>&1
else
	ok "URL publica: $URL"
	info "Esperando a que el tunel quede registrado"
	for i in $(seq 1 30); do
		docker logs cloudflared 2>&1 | grep -q 'Registered tunnel connection' && break
		sleep 2
	done
	sleep 5   # el DNS de trycloudflare tarda unos segundos en propagarse

	# 1. HTTPS real con certificado valido (curl valida el certificado; sin -k)
	codigo=""
	for i in $(seq 1 10); do
		codigo=$(curl -s -o /dev/null -w '%{http_code}' "$URL/")
		[ "$codigo" = "200" ] && break
		sleep 3
	done
	[ "$codigo" = "200" ] && ok "RNF-04: $URL/ responde 200 por HTTPS con certificado valido" \
	                       || falla "HTTPS por el tunel devolvio '$codigo'"
	curl -sI "$URL/" | grep -iE '^(server|cf-ray|strict-transport-security|x-content-type-options):' | sed 's/^/        /'

	# 2. /metrics bloqueado desde fuera (llega con CF-Connecting-IP)
	codigo=$(curl -s -o /dev/null -w '%{http_code}' "$URL/metrics")
	[ "$codigo" != "200" ] && ok "/metrics bloqueado desde internet (HTTP $codigo)" \
	                        || falla "/metrics se puede leer desde internet"

	# 3. Rate limiter por IP real (CF-Connecting-IP): /login permite 5 por minuto
	ultimo=""
	for i in 1 2 3 4 5 6 7; do
		ultimo=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$URL/login" \
			-H 'Content-Type: application/json' -d '{"correo":"prueba@x.com","password":"incorrecta123"}')
	done
	[ "$ultimo" = "429" ] && ok "Rate limiter: /login devuelve 429 tras 5 intentos (usa la IP real de CF-Connecting-IP)" \
	                       || falla "Rate limiter: se esperaba 429 y llego $ultimo"
fi

# --- usuario del exporter con EXPORTER_PASSWORD ---
if docker exec estancias-db psql -U "$USER_NAME" -d "$DB_NAME" -tAc \
	"select 1 from pg_roles where rolname='prometheus_exporter' and pg_has_role(rolname,'pg_monitor','member')" 2>/dev/null | grep -q 1; then
	ok "Usuario prometheus_exporter creado por 03-exporter.sh (con pg_monitor)"
else
	falla "No existe prometheus_exporter (docker logs estancias-db)"
fi

# --- targets de Prometheus (consulta la metrica "up" de cada job; 1 = arriba) ---
info "Revisando targets de Prometheus (hasta 60 s)"
for job in fastapi_app postgres_db; do
	estado=""
	for i in $(seq 1 20); do
		R=$(docker exec prometheus wget -qO- "http://localhost:9090/api/v1/query?query=up%7Bjob%3D%22$job%22%7D" 2>/dev/null)
		estado=$(echo "$R" | grep -oE '"value":\[[0-9.]+,"[01]"\]' | grep -oE '"[01]"' | tr -d '"')
		[ "$estado" = "1" ] && break
		sleep 3
	done
	[ "$estado" = "1" ] && ok "Prometheus: target $job UP" || falla "Prometheus: target $job DOWN o sin datos"
done

echo
$DC ps
echo
if [ "$FALLAS" -eq 0 ]; then echo "${VERDE}Todo bien.${NORMAL}"; else echo "${ROJO}$FALLAS prueba(s) fallaron.${NORMAL}"; fi
[ -n "$URL" ] && echo "URL publica (HTTPS): $URL"
echo "Grafana (solo desde la VM): http://127.0.0.1:3000   usuario: admin"
echo "Nota: la URL de trycloudflare cambia si se reinicia el contenedor cloudflared."
