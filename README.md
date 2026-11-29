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

## Conectar la app a la API

La app lee la URL de la API de la propiedad de Gradle `apiBaseUrl`. Agrega esta línea a
`~/.gradle/gradle.properties` (o pásala con `-PapiBaseUrl=...`):

```
apiBaseUrl=https://xxxx.trycloudflare.com
```

La URL del túnel sale en `docker logs cloudflared 2>&1 | grep trycloudflare`. Si no se configura,
la app usa `http://10.0.2.2:8000`, que es la API corriendo en la misma computadora vista desde el
emulador. Fuera de esa dirección la app solo acepta HTTPS.
