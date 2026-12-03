# Sonrisas de Cristal

App de TC2007B para consultar personal y registrar asistencia en las estancias de la fundación.

## Carpetas

- `app/` contiene la app Android en Kotlin.
- `backend/` contiene FastAPI, PostgreSQL y la configuración de Docker.
- `API/` conserva el ejercicio anterior de la clase.

## Levantar el proyecto

1. Abre Docker Desktop y entra a `backend/`.
2. Copia `.env.example` a `.env`. Completa las contraseñas y pon una clave larga y aleatoria en `JWT_SECRET`.
3. Corre `docker compose up -d --build` y revisa los servicios con `docker compose ps`.
4. Consulta la URL HTTPS con `docker compose logs cloudflared`. Agrega `apiBaseUrl=https://tu-enlace.trycloudflare.com` en `local.properties`, en la raíz del proyecto, usando el enlace que devolvió Docker.
5. Abre el repositorio en Android Studio, ejecuta `app` e inicia sesión con una cuenta de prueba del equipo. Si cambia el enlace del túnel, actualiza `apiBaseUrl` y vuelve a ejecutar la app.

La base se crea con datos de prueba. Para pausar los servicios y conservar esos datos, usa `docker compose stop`.
Al actualizar el backend, `docker compose up -d --build` conserva los datos y agrega los campos de auditoría que falten.

Grafana abre en `http://127.0.0.1:3000`. Entra con el usuario `admin` y la contraseña de `.env`. Prometheus ya aparece como fuente de datos en **Explore**.
