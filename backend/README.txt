COMO LEVANTAR TODO (en la maquina virtual con Docker)
=====================================================
1. Copiar esta carpeta "backend" a la VM y entrar a ella:   cd backend
2. Revisar que .env tenga todos los valores (plantilla en .env.example).
3. Correr:   bash levantar.sh        (si Docker pide permisos:  sudo bash levantar.sh)

levantar.sh borra la base anterior, construye y levanta todos los contenedores, y prueba:
  - HTTPS real por el tunel de Cloudflare (RNF-04) e imprime la URL https://xxxx.trycloudflare.com
  - /metrics bloqueado desde internet
  - rate limiter de /login usando la IP real (CF-Connecting-IP)
  - usuario prometheus_exporter creado con EXPORTER_PASSWORD (database/03-exporter.sh)
  - targets fastapi_app y postgres_db de Prometheus en UP

Notas
  - La API (8000) y Grafana (3000) solo escuchan en 127.0.0.1 de la VM. Desde fuera se entra
    unicamente por la URL de Cloudflare.
  - Se usa un quick tunnel (sin cuenta ni dominio). La URL cambia si se reinicia cloudflared;
    para verla:  docker logs cloudflared 2>&1 | grep trycloudflare
  - cloudflared usa --protocol http2 (TCP 443) porque la red del Tec suele bloquear QUIC/UDP.
  - Para correr ZAP: poner HABILITAR_DOCS=1 en .env, docker compose up -d, escanear, y regresar a 0.
