FROM postgres:16

# Todo .sql/.sh en esta carpeta se ejecuta solo la primera vez que se crea la base (en orden alfabetico)
COPY schema.sql /docker-entrypoint-initdb.d/01-schema.sql
COPY seed.sql /docker-entrypoint-initdb.d/02-seed.sql
# Crea el usuario prometheus_exporter con la contrasena de EXPORTER_PASSWORD
COPY --chmod=755 03-exporter.sh /docker-entrypoint-initdb.d/03-exporter.sh
