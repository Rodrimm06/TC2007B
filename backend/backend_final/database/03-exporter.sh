#!/bin/bash
# Crea el usuario de solo lectura que usa postgres-exporter (Prometheus).
# Se ejecuta solo la primera vez que se crea la base (docker-entrypoint-initdb.d).
# La contrasena viene de EXPORTER_PASSWORD (.env -> docker-compose.yml), nunca se deja fija.
set -euo pipefail

if [ -z "${EXPORTER_PASSWORD:-}" ]; then
	echo "03-exporter.sh: falta EXPORTER_PASSWORD" >&2
	exit 1
fi

# La contrasena se pasa como variable de psql (:'pw') para que quede bien escapada
# aunque tenga comillas o caracteres especiales.
psql -v ON_ERROR_STOP=1 \
	--username "$POSTGRES_USER" \
	--dbname "$POSTGRES_DB" \
	-v pw="$EXPORTER_PASSWORD" <<-'EOSQL'
	CREATE USER prometheus_exporter WITH PASSWORD :'pw';
	GRANT pg_monitor TO prometheus_exporter;
EOSQL

echo "03-exporter.sh: usuario prometheus_exporter creado"
