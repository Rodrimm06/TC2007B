from fastapi import FastAPI, HTTPException, Depends, Request, Path as RutaParam
from dotenv import load_dotenv
from pydantic import BaseModel, Field, StringConstraints
import psycopg2
from contextlib import asynccontextmanager, closing
from psycopg2.extras import RealDictCursor
from typing import Optional, Literal, Annotated
import ipaddress
import os
from datetime import date, time
from pathlib import Path
from fastapi.responses import JSONResponse, Response
from prometheus_client import generate_latest, CONTENT_TYPE_LATEST
import jwt
import bcrypt
from datetime import datetime, timedelta, timezone
from fastapi.security import HTTPBearer
from prometheus_fastapi_instrumentator import Instrumentator
from slowapi import Limiter
from slowapi.util import get_remote_address
from slowapi.errors import RateLimitExceeded
from slowapi.middleware import SlowAPIMiddleware
from slowapi import _rate_limit_exceeded_handler


load_dotenv(dotenv_path=Path(__file__).resolve().parent.parent / ".env")

# Swagger y OpenAPI apagados por defecto. Se encienden con HABILITAR_DOCS=1 solo cuando se corre ZAP
DOCS = os.getenv("HABILITAR_DOCS", "0").lower() in ("1", "true")
@asynccontextmanager
async def inicio(app):
	# Agrega los datos de captura también cuando ya existe el volumen de PostgreSQL.
	with closing(conectar()) as conn, conn, conn.cursor() as cur:
		cur.execute("""
			ALTER TABLE asistencia
			ADD COLUMN IF NOT EXISTS id_encargado_salida INT REFERENCES usuario(id),
			ADD COLUMN IF NOT EXISTS fecha_registro_salida TIMESTAMPTZ
		""")
	yield


app = FastAPI(docs_url="/docs" if DOCS else None, redoc_url=None, openapi_url="/openapi.json" if DOCS else None, lifespan=inicio)

# Redes desde las que se confia en el proxy (red de Docker). Se pueden cambiar con PROXIES_CONFIABLES
REDES_CONFIABLES = [ipaddress.ip_network(r.strip()) for r in os.getenv("PROXIES_CONFIABLES", "172.16.0.0/12").split(",") if r.strip()]

# Revisa si la peticion llega desde la red de Docker (tunel, Prometheus, etc)
def desde_red_docker(request: Request):
	if request.client is None:
		return False
	try:
		ip = ipaddress.ip_address(request.client.host)
	except ValueError:
		return False
	return any(ip in red for red in REDES_CONFIABLES)

# IP real del cliente para el rate limiter. Detras del tunel de Cloudflare la IP de la conexion es la del
# contenedor, asi que solo si viene de la red de Docker se usa CF-Connecting-IP (si no, cualquiera la podria falsificar)
def ip_cliente(request: Request):
	if desde_red_docker(request):
		cf = request.headers.get("cf-connecting-ip")
		if cf:
			try:
				return str(ipaddress.ip_address(cf.strip()))
			except ValueError:
				pass
	return get_remote_address(request)

# /metrics solo lo puede leer Prometheus por la red interna. Todo lo que pasa por Cloudflare trae
# CF-Connecting-IP (Cloudflare la pone siempre), asi que esas peticiones se rechazan aunque vengan del contenedor del tunel
def es_scrape_interno(request: Request):
	if not desde_red_docker(request):
		return False
	for cabecera in ("cf-connecting-ip", "cf-ray", "x-forwarded-for"):
		if cabecera in request.headers:
			return False
	return True

# Para prometheus (la ruta /metrics se define mas abajo para poder restringirla)
Instrumentator(excluded_handlers=["/metrics"]).instrument(app)

# Para rate limiter (limite global por IP contra denegacion de servicio, y limites mas estrictos en login y registro)
limiter = Limiter(key_func=ip_cliente, default_limits=["120/minute"])
app.state.limiter = limiter
app.add_middleware(SlowAPIMiddleware)
app.add_exception_handler(RateLimitExceeded, _rate_limit_exceeded_handler)

JWT_SECRET = os.environ["JWT_SECRET"]

# Cabeceras de seguridad. Tambien se usan en el error 500 porque ese handler corre fuera del middleware
CABECERAS = {
	"X-Content-Type-Options": "nosniff",
	"X-Frame-Options": "DENY",
	"Referrer-Policy": "strict-origin-when-cross-origin",
	"Content-Security-Policy": "default-src 'self'",
	"Strict-Transport-Security": "max-age=31536000; includeSubDomains"
}

# Swagger carga sus scripts de un CDN, por eso solo en /docs (y solo si esta habilitado) se relaja la CSP
CSP_DOCS = "default-src 'self'; script-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net; style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net; img-src 'self' data: https://fastapi.tiangolo.com"

@app.middleware("http")
async def cabeceras_seguridad(request: Request, call_next):
	ruta = request.url.path.rstrip("/")
	if ruta == "/metrics" and not es_scrape_interno(request):
		response = JSONResponse(status_code=404, content={"detail": "Not Found"})
	else:
		response = await call_next(request)
	for nombre, valor in CABECERAS.items():
		response.headers[nombre] = valor
	if DOCS and ruta == "/docs":
		response.headers["Content-Security-Policy"] = CSP_DOCS
	return response

# Metodo GET de metricas para Prometheus (el middleware de arriba solo la deja pasar desde la red interna)
@app.get("/metrics", include_in_schema=False)
@limiter.exempt
def metricas():
	return Response(generate_latest(), media_type=CONTENT_TYPE_LATEST)

# Conexion a la base de datos
def conectar():
	return psycopg2.connect(
		host=os.getenv("DB_HOST", "localhost"),
		dbname=os.getenv("DB_NAME", "estancias"),
		user=os.getenv("DB_USER", "estancias"),
		port=os.getenv("DB_PORT", "8080"),
		password=os.environ["USER_PASSWORD"],
		cursor_factory=RealDictCursor  # para que devuelva diccionarios y no tuplas
	)


@app.get("/")
async def root():
    return {"message": "Hello World"}

# Hora actual de Monterrey
def ahora():
	return datetime.now(timezone(timedelta(hours=-6)))

# Tipos reutilizables para validar la entrada (sin NUL, con tope de largo y con ids dentro del rango de INT)
Texto = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=255, pattern=r"^[^\x00]+$")]
Correo = Annotated[str, StringConstraints(strip_whitespace=True, max_length=255, pattern=r"^[^@\s\x00]+@[^@\s\x00]+\.[^@\s\x00]+$")]
Contrasena = Annotated[str, StringConstraints(max_length=128, pattern=r"^[^\x00]+$")]
Id = Annotated[int, Field(ge=1, le=2147483647)]
IdRuta = Annotated[int, RutaParam(ge=1, le=2147483647)]
TipoPersonal = Literal["MAESTRA_TITULAR", "ASISTENTE", "COCINA", "LIMPIEZA", "ADMINISTRATIVO"]
TipoIncidencia = Literal["FALTA", "RETARDO", "INCIDENCIA"]

# Modelo para representar las estancias
class estancia(BaseModel):
	nombre: Texto
	ubicacion: Texto

# Modelo para representar los usuarios
class usuario(BaseModel):
	estancia_id: Optional[Id] = None
	nombre: Texto
	correo: Correo
	password: Contrasena
	rol: Literal["COORDINADORA", "DIRECCION"]

# Modelo para representar al personal
class personal(BaseModel):
	estancia_id: Id
	nombre: Texto
	tipo: TipoPersonal

#Modelo para representar una sala
class sala(BaseModel):
	estancia_id: Id
	nombre: Texto
	personal_minimo: Annotated[int, Field(ge=1, le=1000)]

# Modelo para representar un turno
class turno(BaseModel):
	t_inicio: time
	t_final: time
	nombre: Texto

# Modelo para representar un horario
class horario(BaseModel):
	id_personal: Id
	id_turno: Id
	id_sala: Id
	fecha: date

# Modelo para representar la asistencia
class asistencia(BaseModel):
	id_personal: Id
	id_turno: Id
	id_sala: Id
	fecha: date
	hora_entrada: time
	hora_salida: Optional[time] = None
	estatus: Literal["PRESENTE", "RETARDO", "FALTA"]

# Modelo para representar una incidencia
class incidencia(BaseModel):
	id_personal: Id
	tipo: TipoIncidencia
	motivo: Texto
	fecha: date
	id_turno: Optional[Id] = None
	id_sala: Optional[Id] = None


# Modelo para registrar la salida (si no se manda hora se usa la actual)
class salida(BaseModel):
	hora_salida: Optional[time] = None

# Modelo para registrar la entrada de varias personas a la vez
class asistencia_grupal(BaseModel):
	ids_personal: Annotated[list[Id], Field(min_length=1, max_length=100)]
	id_turno: Id
	id_sala: Id
	fecha: date
	hora_entrada: time
	estatus: Literal["PRESENTE", "RETARDO"] = "PRESENTE"

# Modelo para editar personal
class personal_editar(BaseModel):
	nombre: Optional[Texto] = None
	tipo: Optional[TipoPersonal] = None

# Modelo para dar de baja (si no se manda fecha es hoy)
class baja(BaseModel):
	fecha_baja: Optional[date] = None


# Errores comunes de la base de Datos
@app.exception_handler(psycopg2.errors.UniqueViolation)
async def error_duplicado(request, exc):
	return JSONResponse(status_code=409, content={"detail": "Ese registro ya existe"})

@app.exception_handler(psycopg2.errors.ForeignKeyViolation)
async def error_referencia(request, exc):
	return JSONResponse(status_code=400, content={"detail": "Hace referencia a un registro que no existe"})

# Error generico
@app.exception_handler(Exception)
async def error_interno(request, exc):
        return JSONResponse(
                status_code=500,
                content={"detail": "Error interno del servidor"},
                headers=CABECERAS
        )

# Modelo para iniciar sesion
class login(BaseModel):
	correo: Correo
	password: Contrasena

# Hash de mentira para que tarde lo mismo si el correo no existe (Medida de seguridad)
HASH_FALSO = bcrypt.hashpw(b"falso", bcrypt.gensalt()).decode()


# Crea el token con el id, el rol y la estancia del usuario
def crear_token(u):
    ahora_utc = datetime.now(timezone.utc)
    datos = {
        "sub": str(u["id"]),
        "rol": u["rol"],
        "estancia_id": u["estancia_id"],
        "iat": ahora_utc,
        "exp": ahora_utc + timedelta(hours=8)
    }
    return jwt.encode(datos, JWT_SECRET, algorithm="HS256")


# Metodo POST de login
@app.post("/login")
@limiter.limit("5/minute")
def iniciar_sesion(request: Request, l: login):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM usuario WHERE correo = %s", (l.correo,))
	u = cur.fetchone()
	conn.close()
	password = l.password.encode()
	if len(password) > 72:
		raise HTTPException(status_code=401, detail="Correo o contraseña incorrectos")
	guardado = u["password_hash"] if u and u["password_hash"] else HASH_FALSO
	valido = bcrypt.checkpw(password, guardado.encode())
	if u is None or u["password_hash"] is None or not valido:
		raise HTTPException(status_code=401, detail="Correo o contraseña incorrectos")
	return {"access_token": crear_token(u), "token_type": "bearer", "rol": u["rol"], "estancia_id": u["estancia_id"], "nombre": u["nombre"]}


esquema = HTTPBearer(auto_error=False)


# Lee el token del header Authorization y devuelve los datos del usuario
def usuario_actual(cred = Depends(esquema)):
    if cred is None:
        raise HTTPException(status_code=401, detail="Falta el token")

    try:
        datos = jwt.decode(
            cred.credentials,
            JWT_SECRET,
            algorithms=["HS256"],
            options={"require": ["sub", "rol", "iat", "exp"]}
        )

        if "estancia_id" not in datos:
            raise jwt.InvalidTokenError()

        id_usuario = int(datos["sub"])

        if id_usuario <= 0 or datos["rol"] not in ("COORDINADORA", "DIRECCION"):
            raise jwt.InvalidTokenError()

        if datos["estancia_id"] is not None:
            if not isinstance(datos["estancia_id"], int) or datos["estancia_id"] <= 0:
                raise jwt.InvalidTokenError()

    except jwt.ExpiredSignatureError:
        raise HTTPException(status_code=401, detail="El token expiro")

    except (jwt.InvalidTokenError, ValueError, TypeError):
        raise HTTPException(status_code=401, detail="Token invalido")

    conn = conectar()
    cur = conn.cursor()

    cur.execute(
        "SELECT id, rol, estancia_id FROM usuario WHERE id = %s AND password_hash IS NOT NULL",
        (id_usuario,)
    )

    u = cur.fetchone()
    conn.close()

    if u is None:
        raise HTTPException(status_code=401, detail="Usuario no valido")

    if u["rol"] != datos["rol"] or u["estancia_id"] != datos["estancia_id"]:
        raise HTTPException(status_code=401, detail="Token invalido")

    return {
        "id": u["id"],
        "rol": u["rol"],
        "estancia_id": u["estancia_id"]
    }


# Deja pasar solo a los roles indicados
def requiere_rol(*roles):
	def revisar(u = Depends(usuario_actual)):
		if u["rol"] not in roles:
			raise HTTPException(status_code=403, detail="No tienes permiso para esto")
		return u
	return revisar

# La coordinadora solo puede tocar su propia estancia
def revisar_estancia(u, estancia_id):
	if u["rol"] == "COORDINADORA" and u["estancia_id"] != estancia_id:
		raise HTTPException(status_code=403, detail="Esa estancia no es la tuya")

# Revisa que la persona sea de la estancia del usuario
def revisar_persona(u, id_personal):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT estancia_id FROM personal WHERE id = %s", (id_personal,))
	persona = cur.fetchone()
	conn.close()
	if persona is None:
		raise HTTPException(status_code=404, detail="Persona no encontrada")
	revisar_estancia(u, persona["estancia_id"])

# Revisa que la sala sea de la estancia del usuario
def revisar_sala(u, id_sala):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT estancia_id FROM sala WHERE id = %s", (id_sala,))
	sala = cur.fetchone()
	conn.close()
	if sala is None:
		raise HTTPException(status_code=404, detail="Sala no encontrada")
	revisar_estancia(u, sala["estancia_id"])

# Metodo POST de usuarios (solo Direccion)
@app.post("/usuarios")
@limiter.limit("10/minute")
def registrar_usuario(request: Request, n: usuario, u = Depends(requiere_rol("DIRECCION"))):
	if len(n.password) < 10 or len(n.password.encode()) > 72:
		raise HTTPException(status_code=422, detail="La contraseña debe tener entre 10 y 72 caracteres")
	if n.rol == "COORDINADORA" and n.estancia_id is None:
		raise HTTPException(status_code=422, detail="Una coordinadora necesita estancia_id")
	hash_nuevo = bcrypt.hashpw(n.password.encode(), bcrypt.gensalt()).decode()
	conn = conectar()
	cur = conn.cursor()
	cur.execute("INSERT INTO usuario (estancia_id, nombre, correo, password_hash, rol) VALUES (%s, %s, %s, %s, %s) RETURNING id, estancia_id, nombre, correo, rol", (n.estancia_id, n.nombre, n.correo, hash_nuevo, n.rol))
	nuevo = cur.fetchone()
	conn.commit()
	conn.close()
	return nuevo

# Metodo GET de usuarios (solo Direccion, nunca regresa la contrasena)
@app.get("/usuarios")
def ver_usuarios(u = Depends(requiere_rol("DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT id, estancia_id, nombre, correo, rol, password_hash IS NOT NULL AS con_acceso FROM usuario ORDER BY rol, nombre")
	usuarios = cur.fetchall()
	conn.close()
	return usuarios

# Metodo DELETE de usuarios (solo Direccion)
# Si la cuenta ya registro asistencias o incidencias no se borra para no perder quien capturo cada dato (RF-09):
# se le quita el acceso y se conserva el historial
@app.delete("/usuarios/{usuario_id}")
def eliminar_usuario(usuario_id: IdRuta, u = Depends(requiere_rol("DIRECCION"))):
	if usuario_id == u["id"]:
		raise HTTPException(status_code=409, detail="No puedes eliminar tu propia cuenta")
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT id FROM usuario WHERE id = %s FOR UPDATE", (usuario_id,))
	if cur.fetchone() is None:
		conn.close()
		raise HTTPException(status_code=404, detail="Usuario no encontrado")
	cur.execute("""
		SELECT (SELECT COUNT(*) FROM asistencia WHERE id_encargado = %s OR id_encargado_salida = %s)
			+ (SELECT COUNT(*) FROM incidencia WHERE id_encargado = %s) AS registros
	""", (usuario_id, usuario_id, usuario_id))
	if cur.fetchone()["registros"] > 0:
		cur.execute("UPDATE usuario SET password_hash = NULL WHERE id = %s", (usuario_id,))
		conn.commit()
		conn.close()
		return {"id": usuario_id, "eliminado": False, "acceso_quitado": True}
	cur.execute("DELETE FROM usuario WHERE id = %s", (usuario_id,))
	conn.commit()
	conn.close()
	return {"id": usuario_id, "eliminado": True, "acceso_quitado": True}

# Metodo GET de estancias
@app.get("/estancias")
def ver_estancias(u = Depends(requiere_rol("DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM estancia ORDER BY id")
	estancias = cur.fetchall()
	conn.close()
	return estancias

# Metodo GET de estancia particular
@app.get("/estancias/{estancia_id}")
def ver_estancia(estancia_id: IdRuta, u = Depends(requiere_rol("COORDINADORA", "DIRECCION"))):
	revisar_estancia(u, estancia_id)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM estancia WHERE id = %s", (estancia_id,))
	estancia = cur.fetchone()
	conn.close()
	if estancia is None:
		raise HTTPException(status_code=404, detail="Estancia no encontrada")
	return estancia

# Metodo POST de estancias
@app.post("/estancias")
def registrar_estancia(e: estancia, u = Depends(requiere_rol("DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("INSERT INTO estancia (nombre, ubicacion) VALUES (%s, %s) RETURNING *", (e.nombre, e.ubicacion))
	estancia = cur.fetchone()
	conn.commit()
	conn.close()
	return estancia

# Metodo DELETE de estancias (solo Direccion)
# Solo se puede si ya no tiene personal ni cuentas, para no dejar registros sin estancia
@app.delete("/estancias/{estancia_id}")
def eliminar_estancia(estancia_id: IdRuta, u = Depends(requiere_rol("DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT id FROM estancia WHERE id = %s", (estancia_id,))
	if cur.fetchone() is None:
		conn.close()
		raise HTTPException(status_code=404, detail="Estancia no encontrada")
	cur.execute("SELECT (SELECT COUNT(*) FROM personal WHERE estancia_id = %s) AS personal, (SELECT COUNT(*) FROM usuario WHERE estancia_id = %s) AS cuentas, (SELECT COUNT(*) FROM tarea WHERE id_estancia = %s) AS tareas", (estancia_id, estancia_id, estancia_id))
	uso = cur.fetchone()
	if uso["personal"] > 0 or uso["cuentas"] > 0 or uso["tareas"] > 0:
		conn.close()
		raise HTTPException(status_code=409, detail="La estancia todavía tiene personal o cuentas asignadas. Quítalos antes de eliminarla.")
	cur.execute("DELETE FROM sala WHERE estancia_id = %s", (estancia_id,))
	cur.execute("DELETE FROM estancia WHERE id = %s", (estancia_id,))
	conn.commit()
	conn.close()
	return {"id": estancia_id, "eliminado": True}

# Metodo GET de todo el personal
@app.get("/personal")
def ver_personal(u = Depends(requiere_rol("DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM personal ORDER BY id")
	personal = cur.fetchall()
	conn.close()
	return personal

# Metodo GET de persona particular
@app.get("/personal/{persona_id}")
def ver_persona(persona_id: IdRuta, u = Depends(requiere_rol("COORDINADORA", "DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM personal WHERE id = %s", (persona_id,))
	persona = cur.fetchone()
	conn.close()
	if persona is None:
		raise HTTPException(status_code=404, detail="Persona no encontrada")
	revisar_estancia(u, persona["estancia_id"])
	return persona

# Metodo GET del personal de una estancia
@app.get("/personal/estancia/{estancia_id}")
def ver_personal_estancia(estancia_id: IdRuta, u = Depends(requiere_rol("COORDINADORA", "DIRECCION"))):
	revisar_estancia(u, estancia_id)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM personal WHERE estancia_id = %s ORDER BY nombre", (estancia_id,))
	personal = cur.fetchall()
	conn.close()
	return personal


# Metodo POST del personal
@app.post("/personal")
def registrar_personal(p: personal, u = Depends(requiere_rol("COORDINADORA"))):
	revisar_estancia(u, p.estancia_id)
	conn = conectar()
	cur = conn.cursor()
		# La fecha de alta se toma de Monterrey, igual que la baja
	cur.execute("INSERT INTO personal (estancia_id, nombre, tipo, fecha_alta) VALUES (%s, %s, %s, %s) RETURNING *", (p.estancia_id, p.nombre, p.tipo, ahora().date()))
	persona = cur.fetchone()
	conn.commit()
	conn.close()
	return persona

# Metodo GET de sala
@app.get("/sala/{estancia_id}")
def ver_sala(estancia_id: IdRuta, u = Depends(requiere_rol("COORDINADORA", "DIRECCION"))):
	revisar_estancia(u, estancia_id)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM sala WHERE estancia_id = %s ORDER BY nombre", (estancia_id,))
	sala = cur.fetchall()
	conn.close()
	return sala

# Metodo POST de sala
@app.post("/sala")
def regisrtrar_sala(s: sala, u = Depends(requiere_rol("DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("INSERT INTO sala (estancia_id, nombre, min_personal) VALUES (%s, %s, %s) RETURNING *", (s.estancia_id, s.nombre, s.personal_minimo))
	sala = cur.fetchone()
	conn.commit()
	conn.close()
	return sala

# Metodo GET de turno
@app.get("/turnos")
def ver_turnos(u = Depends(requiere_rol("COORDINADORA", "DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM turno ORDER BY id")
	turno = cur.fetchall()
	conn.close()
	return turno

# Metodo GET de un turno
@app.get("/turnos/{id_turno}")
def ver_turno(id_turno: IdRuta, u = Depends(requiere_rol("COORDINADORA", "DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM turno WHERE id = %s", (id_turno,))
	turno = cur.fetchone()
	conn.close()
	if turno is None:
		raise HTTPException(status_code=404, detail="Turno no encontrado")
	return turno


# Metodo POST de turno
@app.post("/turnos")
def registrar_turno(t: turno, u = Depends(requiere_rol("DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("INSERT INTO turno (hora_inicio, hora_fin, nombre) VALUES (%s, %s, %s) RETURNING *", (t.t_inicio, t.t_final, t.nombre))
	turno = cur.fetchone()
	conn.commit()
	conn.close()
	return turno

# Metodo GET de todos los horarios
@app.get("/horarios")
def ver_horarios(u = Depends(requiere_rol("DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM horario ORDER BY fecha, id")
	horarios = cur.fetchall()
	conn.close()
	return horarios

# Metodo GET de los horarios de una estancia en un dia
@app.get("/horarios/estancia/{estancia_id}")
def ver_horarios_estancia(estancia_id: IdRuta, fecha: date, u = Depends(requiere_rol("COORDINADORA", "DIRECCION"))):
	revisar_estancia(u, estancia_id)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT h.*, p.nombre AS persona, t.nombre AS turno, t.hora_inicio, t.hora_fin FROM horario h JOIN personal p ON p.id = h.id_personal JOIN turno t ON t.id = h.id_turno WHERE p.estancia_id = %s AND h.fecha = %s ORDER BY t.hora_inicio, p.nombre", (estancia_id, fecha))
	horarios = cur.fetchall()
	conn.close()
	return horarios

# Ver si el personal esta activo o dado de baja
def revisar_personal_activo(id_personal):
    conn = conectar()
    cur = conn.cursor()

    cur.execute(
        "SELECT estatus FROM personal WHERE id = %s",
        (id_personal,)
    )
    persona = cur.fetchone()

    conn.close()

    if persona is None:
        raise HTTPException(status_code=404, detail="Personal no encontrado")

    if persona["estatus"] != "ACTIVO":
        raise HTTPException(status_code=400, detail="El personal no está activo")


# Metodo POST de horario
@app.post("/horarios")
def registrar_horario(h: horario, u = Depends(requiere_rol("COORDINADORA"))):
	revisar_persona(u, h.id_personal)
	revisar_sala(u, h.id_sala)
	revisar_personal_activo(h.id_personal)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("INSERT INTO horario (id_personal, id_turno, id_sala, fecha) VALUES (%s, %s, %s, %s) RETURNING *", (h.id_personal, h.id_turno, h.id_sala, h.fecha))
	horario = cur.fetchone()
	conn.commit()
	conn.close()
	return horario

# Metodo GET de toda la asistencia
@app.get("/asistencia")
def ver_asistencias(u = Depends(requiere_rol("DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM asistencia ORDER BY fecha, id")
	asistencias = cur.fetchall()
	conn.close()
	return asistencias

# Metodo GET de la asistencia de una estancia en un dia
@app.get("/asistencia/estancia/{estancia_id}")
def ver_asistencia_estancia(estancia_id: IdRuta, fecha: date, u = Depends(requiere_rol("COORDINADORA", "DIRECCION"))):
	revisar_estancia(u, estancia_id)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("""
		SELECT a.*, p.nombre AS persona, t.nombre AS turno,
			e.nombre AS encargado_entrada, s.nombre AS encargado_salida,
			(a.fecha_registro AT TIME ZONE current_setting('TimeZone')) AT TIME ZONE 'America/Monterrey' AS captura_entrada,
			a.fecha_registro_salida AT TIME ZONE 'America/Monterrey' AS captura_salida
		FROM asistencia a
		JOIN personal p ON p.id = a.id_personal
		JOIN turno t ON t.id = a.id_turno
		JOIN usuario e ON e.id = a.id_encargado
		LEFT JOIN usuario s ON s.id = a.id_encargado_salida
		WHERE p.estancia_id = %s AND a.fecha = %s
		ORDER BY p.nombre, t.hora_inicio, a.id
	""", (estancia_id, fecha))
	asistencias = cur.fetchall()
	conn.close()
	return asistencias

# Metodo POST de asistencia
@app.post("/asistencia")
def registrar_asistencia(a: asistencia, u = Depends(requiere_rol("COORDINADORA"))):
	revisar_persona(u, a.id_personal)
	revisar_sala(u, a.id_sala)
	revisar_personal_activo(a.id_personal)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("""
		INSERT INTO asistencia (id_personal, id_encargado, id_turno, id_sala, fecha, hora_entrada,
			hora_salida, estatus, id_encargado_salida, fecha_registro_salida)
		VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, CASE WHEN %s THEN CURRENT_TIMESTAMP END)
		RETURNING *
	""", (a.id_personal, u["id"], a.id_turno, a.id_sala, a.fecha, a.hora_entrada,
		a.hora_salida, a.estatus, u["id"] if a.hora_salida is not None else None, a.hora_salida is not None))
	asistencia = cur.fetchone()
	conn.commit()
	conn.close()
	return asistencia

# Metodo GET de todas las incidencias
@app.get("/incidencias")
def ver_incidencias(u = Depends(requiere_rol("DIRECCION"))):
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT * FROM incidencia ORDER BY fecha DESC, id DESC")
	incidencias = cur.fetchall()
	conn.close()
	return incidencias

# Metodo GET de las incidencias de una estancia
@app.get("/incidencias/estancia/{estancia_id}")
def ver_incidencias_estancia(estancia_id: IdRuta, u = Depends(requiere_rol("COORDINADORA", "DIRECCION"))):
	revisar_estancia(u, estancia_id)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT i.*, p.nombre AS persona FROM incidencia i JOIN personal p ON p.id = i.id_personal WHERE p.estancia_id = %s ORDER BY i.fecha DESC, i.id DESC", (estancia_id,))
	incidencias = cur.fetchall()
	conn.close()
	return incidencias

# Metodo POST de incidencia
@app.post("/incidencias")
def registrar_incidencia(i: incidencia, u = Depends(requiere_rol("COORDINADORA"))):
	revisar_persona(u, i.id_personal)
	if i.fecha > ahora().date():
		raise HTTPException(status_code=422, detail="La fecha de la incidencia no puede ser futura")
	if (i.id_turno is None) != (i.id_sala is None):
		raise HTTPException(status_code=422, detail="Selecciona turno y sala para registrar la falta")
	if i.id_sala is not None:
		revisar_sala(u, i.id_sala)
	with closing(conectar()) as conn, conn, conn.cursor() as cur:
		cur.execute("SELECT fecha_alta, fecha_baja FROM personal WHERE id = %s FOR UPDATE", (i.id_personal,))
		persona = cur.fetchone()
		if persona is None:
			raise HTTPException(status_code=404, detail="Personal no encontrado")
		if (persona["fecha_alta"] and i.fecha < persona["fecha_alta"]) or (persona["fecha_baja"] and i.fecha > persona["fecha_baja"]):
			raise HTTPException(status_code=422, detail="La persona no trabajaba en esa fecha")
		cur.execute("""
			SELECT * FROM incidencia WHERE id_personal = %s AND tipo = %s AND motivo = %s AND fecha = %s
		""", (i.id_personal, i.tipo, i.motivo, i.fecha))
		anterior = cur.fetchone()
		if anterior is not None:
			return anterior

		if i.tipo == "FALTA":
			cur.execute("""
				SELECT 1 FROM asistencia WHERE id_personal = %s AND fecha = %s AND hora_entrada IS NOT NULL
			""", (i.id_personal, i.fecha))
			if cur.fetchone() is not None:
				raise HTTPException(status_code=409, detail="La persona tiene una entrada registrada en esa fecha")
			# La falta de la jornada cuenta en cada sala y turno que estaban programados.
			cur.execute("SELECT id_turno, id_sala FROM horario WHERE id_personal = %s AND fecha = %s", (i.id_personal, i.fecha))
			horarios = cur.fetchall()
			if not horarios and i.id_turno is not None:
				horarios = [{"id_turno": i.id_turno, "id_sala": i.id_sala}]
			for h in horarios:
				cur.execute("""
					INSERT INTO asistencia (id_personal, id_encargado, id_turno, id_sala, fecha, estatus)
					VALUES (%s, %s, %s, %s, %s, 'FALTA')
					ON CONFLICT (id_personal, fecha, id_turno) DO UPDATE SET estatus = 'FALTA'
					WHERE asistencia.hora_entrada IS NULL
				""", (i.id_personal, u["id"], h["id_turno"], h["id_sala"], i.fecha))
				if cur.rowcount == 0:
					raise HTTPException(status_code=409, detail="La persona tiene una entrada registrada en esa fecha")

		cur.execute("""
			INSERT INTO incidencia (id_personal, id_encargado, tipo, motivo, fecha)
			VALUES (%s, %s, %s, %s, %s) RETURNING *
		""", (i.id_personal, u["id"], i.tipo, i.motivo, i.fecha))
		return cur.fetchone()


#----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------
# Metodo PUT de salida de turno
@app.put("/asistencia/{asistencia_id}/salida")
def registrar_salida(asistencia_id: IdRuta, s: Optional[salida] = None, u = Depends(requiere_rol("COORDINADORA"))):
	hora = s.hora_salida if s and s.hora_salida else ahora().time().replace(microsecond=0)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT a.*, p.estancia_id FROM asistencia a JOIN personal p ON p.id = a.id_personal WHERE a.id = %s FOR UPDATE OF a", (asistencia_id,))
	a = cur.fetchone()
	if a is None:
		conn.close()
		raise HTTPException(status_code=404, detail="Asistencia no encontrada")
	revisar_estancia(u, a["estancia_id"])
	if a["hora_entrada"] is None:
		conn.close()
		raise HTTPException(status_code=409, detail="Esta asistencia no tiene entrada registrada")
	if a["hora_salida"] is not None:
		conn.close()
		# Si es la misma hora se regresa igual, asi un reintento al sincronizar no falla (RF-08)
		if a["hora_salida"] == hora:
			a.pop("estancia_id")
			return a
		raise HTTPException(status_code=409, detail="La salida ya fue registrada")
	if hora <= a["hora_entrada"]:
		conn.close()
		raise HTTPException(status_code=422, detail="La salida debe ser posterior a la entrada")
	cur.execute("""
		UPDATE asistencia SET hora_salida = %s, id_encargado_salida = %s,
			fecha_registro_salida = CURRENT_TIMESTAMP WHERE id = %s RETURNING *
	""", (hora, u["id"], asistencia_id))
	asistencia = cur.fetchone()
	conn.commit()
	conn.close()
	return asistencia

# Metodo POST de entrada grupal
@app.post("/asistencia/grupal")
def registrar_asistencia_grupal(g: asistencia_grupal, u = Depends(requiere_rol("COORDINADORA"))):
	ids = list(dict.fromkeys(g.ids_personal))
	revisar_sala(u, g.id_sala)
	conn = conectar()
	cur = conn.cursor()
	# Todo el personal debe ser de la estancia de la coordinadora y estar activo
	cur.execute("SELECT id, estatus FROM personal WHERE id = ANY(%s) AND estancia_id = %s", (ids, u["estancia_id"]))
	validos = {p["id"]: p["estatus"] for p in cur.fetchall()}
	invalidos = [i for i in ids if i not in validos or validos[i] != "ACTIVO"]
	if invalidos:
		conn.close()
		raise HTTPException(status_code=422, detail={"mensaje": "Hay personal que no existe, no es de tu estancia o esta dado de baja", "ids": invalidos})
	registradas = []
	for i in ids:
		cur.execute("INSERT INTO asistencia (id_personal, id_encargado, id_turno, id_sala, fecha, hora_entrada, estatus) VALUES (%s, %s, %s, %s, %s, %s, %s) ON CONFLICT (id_personal, fecha, id_turno) DO NOTHING RETURNING *", (i, u["id"], g.id_turno, g.id_sala, g.fecha, g.hora_entrada, g.estatus))
		fila = cur.fetchone()
		if fila is not None:
			registradas.append(fila)
	ya_registrados = [i for i in ids if i not in [r["id_personal"] for r in registradas]]
	cobertura = [c for c in calcular_cobertura(cur, g.fecha, u["estancia_id"]) if c["sala_id"] == g.id_sala and c["turno_id"] == g.id_turno]
	conn.commit()
	conn.close()
	return {"registradas": registradas, "ya_registrados": ya_registrados, "cobertura": cobertura[0] if cobertura else None}

# Metodo PUT para editar personal
@app.put("/personal/{persona_id}")
def editar_personal(persona_id: IdRuta, p: personal_editar, u = Depends(requiere_rol("COORDINADORA"))):
	if p.nombre is None and p.tipo is None:
		raise HTTPException(status_code=422, detail="Manda al menos un campo para editar (nombre o tipo)")
	revisar_persona(u, persona_id)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("UPDATE personal SET nombre = COALESCE(%s, nombre), tipo = COALESCE(%s, tipo) WHERE id = %s RETURNING *", (p.nombre, p.tipo, persona_id))
	persona = cur.fetchone()
	conn.commit()
	conn.close()
	return persona

# Metodo PUT para dar de baja al personal (no se borra para conservar su historial)
@app.put("/personal/{persona_id}/baja")
def dar_de_baja(persona_id: IdRuta, b: Optional[baja] = None, u = Depends(requiere_rol("COORDINADORA"))):
	revisar_persona(u, persona_id)
	fecha = b.fecha_baja if b and b.fecha_baja else ahora().date()
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT estatus, fecha_alta FROM personal WHERE id = %s", (persona_id,))
	persona = cur.fetchone()
	if persona["estatus"] == "INACTIVO":
		conn.close()
		raise HTTPException(status_code=409, detail="Esta persona ya esta dada de baja")
	if persona["fecha_alta"] is not None and fecha < persona["fecha_alta"]:
		conn.close()
		raise HTTPException(status_code=422, detail="La baja no puede ser anterior a la fecha de alta")
	cur.execute("UPDATE personal SET estatus = 'INACTIVO', fecha_baja = %s WHERE id = %s RETURNING *", (fecha, persona_id))
	persona = cur.fetchone()
	conn.commit()
	conn.close()
	return persona

# Metodo DELETE de personal (para altas capturadas por error)
# Las bajas, las asistencias, los horarios y las incidencias se conservan para el historial.
@app.delete("/personal/{persona_id}")
def eliminar_personal(persona_id: IdRuta, u = Depends(requiere_rol("COORDINADORA"))):
	revisar_persona(u, persona_id)
	conn = conectar()
	cur = conn.cursor()
	cur.execute("""
		SELECT (SELECT COUNT(*) FROM asistencia WHERE id_personal = %s)
			+ (SELECT COUNT(*) FROM horario WHERE id_personal = %s)
			+ (SELECT COUNT(*) FROM incidencia WHERE id_personal = %s)
			+ (SELECT COUNT(*) FROM tarea WHERE id_responsable = %s)
			+ (SELECT COUNT(*) FROM personal WHERE id = %s AND fecha_baja IS NOT NULL) AS registros
	""", (persona_id, persona_id, persona_id, persona_id, persona_id))
	if cur.fetchone()["registros"] > 0:
		conn.close()
		raise HTTPException(status_code=409, detail="Esta persona ya forma parte del historial de la estancia.")
	cur.execute("DELETE FROM personal WHERE id = %s", (persona_id,))
	conn.commit()
	conn.close()
	return {"id": persona_id, "eliminado": True}

# Calcula la cobertura de cada sala por turno en un dia (de una estancia o de todas)
# Cruza horario con asistencia. En fechas anteriores incluye a quienes aún trabajaban ese día.
# Estados: COMPLETA (hay presentes suficientes), PENDIENTE (faltan pero aun alcanzan con los que no se reportan)
# e INSUFICIENTE (ya no se llega al minimo, genera alerta). Los retardos cuentan como presentes
def calcular_cobertura(cur, fecha, estancia_id=None):
	cur.execute("""
		SELECT s.id AS sala_id, s.estancia_id, s.nombre AS sala, s.min_personal AS minimo, t.id AS turno_id, t.nombre AS turno,
			COUNT(*) AS programados,
			COUNT(*) FILTER (WHERE a.hora_entrada IS NOT NULL AND UPPER(COALESCE(a.estatus, '')) NOT IN ('AUSENTE', 'FALTA')) AS presentes,
			COUNT(*) FILTER (WHERE UPPER(a.estatus) = 'RETARDO') AS retardos,
			COUNT(*) FILTER (WHERE UPPER(a.estatus) IN ('AUSENTE', 'FALTA')) AS ausentes,
			COUNT(*) FILTER (WHERE a.id IS NULL) AS sin_reportar
		FROM (SELECT * FROM horario WHERE fecha = %s) h
		FULL OUTER JOIN (SELECT * FROM asistencia WHERE fecha = %s) a ON a.id_personal = h.id_personal AND a.id_turno = h.id_turno
		JOIN personal p ON p.id = COALESCE(a.id_personal, h.id_personal)
			AND (p.estatus = 'ACTIVO' OR p.fecha_baja >= %s)
		JOIN sala s ON s.id = COALESCE(a.id_sala, h.id_sala) AND s.estancia_id = p.estancia_id
		JOIN turno t ON t.id = COALESCE(a.id_turno, h.id_turno)
		WHERE (%s::int IS NULL OR s.estancia_id = %s)
		GROUP BY s.id, s.estancia_id, s.nombre, s.min_personal, t.id, t.nombre, t.hora_inicio
		ORDER BY s.nombre, t.hora_inicio
	""", (fecha, fecha, fecha, estancia_id, estancia_id))
	salas = cur.fetchall()
	for s in salas:
		# Si el dia ya paso, quien no se reporto cuenta como ausente
		if fecha < ahora().date():
			s["ausentes"] += s["sin_reportar"]
			s["sin_reportar"] = 0
		if s["presentes"] >= s["minimo"]:
			s["estado"] = "COMPLETA"
		elif s["presentes"] + s["sin_reportar"] >= s["minimo"]:
			s["estado"] = "PENDIENTE"
		else:
			s["estado"] = "INSUFICIENTE"
		s["alerta"] = s["estado"] == "INSUFICIENTE"
		s["faltan"] = max(0, s["minimo"] - s["presentes"])
	return salas

# Resume los estados de varias salas en uno solo
def estado_general(estados):
	if "INSUFICIENTE" in estados:
		return "INSUFICIENTE"
	if "PENDIENTE" in estados:
		return "PENDIENTE"
	if "COMPLETA" in estados:
		return "COMPLETA"
	return "SIN_ACTIVIDAD"

# Metodo GET de cobertura de una estancia en un dia (RF-05)
@app.get("/cobertura/estancia/{estancia_id}")
def ver_cobertura_estancia(estancia_id: IdRuta, fecha: Optional[date] = None, u = Depends(requiere_rol("COORDINADORA", "DIRECCION"))):
	revisar_estancia(u, estancia_id)
	fecha = fecha or ahora().date()
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT id FROM estancia WHERE id = %s", (estancia_id,))
	if cur.fetchone() is None:
		conn.close()
		raise HTTPException(status_code=404, detail="Estancia no encontrada")
	salas = calcular_cobertura(cur, fecha, estancia_id)
	conn.close()
	for s in salas:
		s.pop("estancia_id")
	return {"estancia_id": estancia_id, "fecha": fecha, "estado": estado_general([s["estado"] for s in salas]), "hay_alerta": any(s["alerta"] for s in salas), "alertas": [s for s in salas if s["alerta"]], "salas": salas}

# Metodo GET del resumen de cobertura de todas las estancias en un dia (RF-07)
@app.get("/cobertura")
def ver_cobertura(fecha: Optional[date] = None, u = Depends(requiere_rol("DIRECCION"))):
	fecha = fecha or ahora().date()
	conn = conectar()
	cur = conn.cursor()
	cur.execute("SELECT id, nombre, ubicacion FROM estancia ORDER BY id")
	estancias = cur.fetchall()
	salas = calcular_cobertura(cur, fecha)
	conn.close()
	resumen = []
	for e in estancias:
		propias = [s for s in salas if s["estancia_id"] == e["id"]]
		estado = estado_general([s["estado"] for s in propias])
		presentes = sum(s["presentes"] for s in propias)
		programados = sum(s["programados"] for s in propias)
		resumen.append({
			"estancia_id": e["id"],
			"nombre": e["nombre"],
			"ubicacion": e["ubicacion"],
			"estado": estado,
			"cobertura_completa": estado == "COMPLETA",
			"salas_total": len(propias),
			"salas_completas": len([s for s in propias if s["estado"] == "COMPLETA"]),
			"salas_con_alerta": len([s for s in propias if s["alerta"]]),
			"programados": programados,
			"presentes": presentes,
			"retardos": sum(s["retardos"] for s in propias),
			"ausentes": sum(s["ausentes"] for s in propias),
			"porcentaje": round(100 * presentes / programados) if programados else None
		})
	return {"fecha": fecha, "estancias_total": len(resumen), "estancias_completas": len([r for r in resumen if r["cobertura_completa"]]), "estancias_con_alerta": len([r for r in resumen if r["salas_con_alerta"] > 0]), "estancias": resumen}


# Altas, bajas y ausentismo en los últimos 30 días hasta la fecha seleccionada (RF-10).
@app.get("/reportes/estancia/{estancia_id}")
def reporte_mensual(estancia_id: IdRuta, hasta: Optional[date] = None, u = Depends(requiere_rol("DIRECCION"))):
	hoy = ahora().date()
	hasta = hasta or hoy
	if hasta > hoy or hasta < date(2000, 1, 1):
		raise HTTPException(status_code=422, detail="La fecha final del reporte no es válida")
	desde = hasta - timedelta(days=29)
	with closing(conectar()) as conn, conn, conn.cursor() as cur:
		cur.execute("SELECT id FROM estancia WHERE id = %s", (estancia_id,))
		if cur.fetchone() is None:
			raise HTTPException(status_code=404, detail="Estancia no encontrada")
		cur.execute("""
			SELECT nombre, fecha_alta, fecha_baja FROM personal
			WHERE estancia_id = %s AND (fecha_alta BETWEEN %s AND %s OR fecha_baja BETWEEN %s AND %s)
			ORDER BY nombre
		""", (estancia_id, desde, hasta, desde, hasta))
		personal = cur.fetchall()
		cur.execute("""
			SELECT p.nombre AS persona, f.fecha
			FROM (
				SELECT id_personal, fecha FROM asistencia WHERE estatus IN ('FALTA', 'AUSENTE')
				UNION
				SELECT id_personal, fecha FROM incidencia WHERE tipo = 'FALTA'
				UNION
				SELECT h.id_personal, h.fecha FROM horario h WHERE h.fecha < %s
					AND NOT EXISTS (SELECT 1 FROM asistencia a WHERE a.id_personal = h.id_personal
						AND a.fecha = h.fecha AND a.id_turno = h.id_turno)
			) f JOIN personal p ON p.id = f.id_personal
			WHERE p.estancia_id = %s AND f.fecha BETWEEN %s AND %s
				AND (p.fecha_baja IS NULL OR f.fecha <= p.fecha_baja)
			ORDER BY f.fecha DESC, p.nombre
		""", (hoy, estancia_id, desde, hasta))
		faltas = cur.fetchall()
	return {
		"desde": desde, "hasta": hasta,
		"altas": [{"persona": p["nombre"], "fecha": p["fecha_alta"]} for p in personal if p["fecha_alta"] and desde <= p["fecha_alta"] <= hasta],
		"bajas": [{"persona": p["nombre"], "fecha": p["fecha_baja"]} for p in personal if p["fecha_baja"] and desde <= p["fecha_baja"] <= hasta],
		"faltas": faltas,
	}
