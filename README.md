# APP TC2007B — Sistema para Organización y Registro de Personal

Reto con la Fundación Estancias Infantiles Sonrisas de Cristal.

| Carpeta | Contenido |
| --- | --- |
| `app/` | Cliente Android (Kotlin + Jetpack Compose) |
| `backend/` | Servidor: API FastAPI, PostgreSQL 16, Docker Compose, Prometheus/Grafana y túnel HTTPS de Cloudflare |
| `API/` | Versión anterior de la API (Node + Prisma), reemplazada por `backend/` |

## Levantar el backend

Ver `backend/README.txt`. En resumen: copiar `backend/.env.example` a `backend/.env`,
llenar los valores y correr `bash levantar.sh` en la máquina virtual con Docker.

El archivo `.env` nunca se sube al repositorio.
