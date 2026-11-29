-- DATOS DE PRUEBA PARA EVALUACION (se cargan solo la primera vez que se crea la base)
-- Las contrasenas de estos usuarios estan en el README y en el reporte final.
-- Para un despliegue real, quitar la linea COPY seed.sql del Dockerfile de database.

-- Fecha de hoy en Monterrey (para que los horarios y asistencias sean de "hoy")
CREATE TEMP TABLE hoy AS SELECT (NOW() AT TIME ZONE 'America/Monterrey')::date AS d;

INSERT INTO estancia (nombre, ubicacion) VALUES
    ('Arcoíris', 'Monterrey, N.L.'),
    ('Los Girasoles', 'San Pedro Garza García, N.L.'),
    ('Pequeños Pasos', 'San Nicolás de los Garza, N.L.');

INSERT INTO sala (estancia_id, nombre, min_personal)
SELECT e.id, v.sala, v.minimo
FROM (VALUES
    ('Arcoíris', 'Lactantes', 2),
    ('Arcoíris', 'Maternal', 2),
    ('Los Girasoles', 'Exploradores', 2),
    ('Pequeños Pasos', 'Caminadores', 2)
) AS v(estancia, sala, minimo)
JOIN estancia e ON e.nombre = v.estancia;

INSERT INTO turno (nombre, hora_inicio, hora_fin) VALUES
    ('Matutino', '08:00', '16:00'),
    ('Vespertino', '12:00', '20:00');

-- Usuarios de prueba (password_hash es bcrypt, nunca la contrasena en texto plano)
INSERT INTO usuario (estancia_id, nombre, correo, rol, password_hash)
SELECT e.id, v.nombre, v.correo, v.rol, v.hash
FROM (VALUES
    (NULL, 'Robert Salas', 'direccion@sonrisas.example', 'DIRECCION', '$2b$12$QRwgG/30nGM03exy/A0Fo.br69VvlztGg0.yLxqAppACmg8Dvjkxq'),
    ('Arcoíris', 'Mariana Vega', 'coordinadora.arcoiris@sonrisas.example', 'COORDINADORA', '$2b$12$nj4rkAhqiKbV6bVv02vMeOFbzv4BrXgFEkZ7EIIErGj7Mt5Q0Ectm'),
    ('Los Girasoles', 'Laura Pérez', 'coordinadora.girasoles@sonrisas.example', 'COORDINADORA', '$2b$12$19Dgnz/jxEBtbkR4xFLZsOGPrYPn/I0e4SyRvfxQpiVlbeln435dK'),
    ('Pequeños Pasos', 'Carmen Ruiz', 'coordinadora.pasos@sonrisas.example', 'COORDINADORA', '$2b$12$6CwEE7tt14m5yU8IB6lVSea2LDgkm/v97Sll7yfTSsIP11XG1ditW')
) AS v(estancia, nombre, correo, rol, hash)
LEFT JOIN estancia e ON e.nombre = v.estancia;

-- Personal (nombres ficticios). alta/baja son dias antes de hoy
INSERT INTO personal (estancia_id, nombre, tipo, estatus, fecha_alta, fecha_baja)
SELECT e.id, v.nombre, v.tipo, v.estatus,
       hoy.d - v.alta,
       CASE WHEN v.baja IS NULL THEN NULL ELSE hoy.d - v.baja END
FROM (VALUES
    ('Arcoíris', 'Lucía Herrera', 'ASISTENTE', 'ACTIVO', 90, NULL),
    ('Arcoíris', 'Sofía Ramírez', 'MAESTRA_TITULAR', 'ACTIVO', 120, NULL),
    ('Arcoíris', 'Ana Morales', 'ASISTENTE', 'ACTIVO', 60, NULL),
    ('Arcoíris', 'Daniela Cruz', 'MAESTRA_TITULAR', 'ACTIVO', 200, NULL),
    ('Arcoíris', 'Elena Torres', 'ASISTENTE', 'ACTIVO', 45, NULL),
    ('Los Girasoles', 'Marta Soto', 'MAESTRA_TITULAR', 'ACTIVO', 150, NULL),
    ('Los Girasoles', 'Rosa Díaz', 'ASISTENTE', 'ACTIVO', 80, NULL),
    ('Los Girasoles', 'Pilar Vega', 'ASISTENTE', 'ACTIVO', 30, NULL),
    ('Los Girasoles', 'Teresa Ortiz', 'ASISTENTE', 'INACTIVO', 100, 10),
    ('Pequeños Pasos', 'Paola Luna', 'MAESTRA_TITULAR', 'ACTIVO', 5, NULL),
    ('Pequeños Pasos', 'Irene Campos', 'ASISTENTE', 'ACTIVO', 70, NULL)
) AS v(estancia, nombre, tipo, estatus, alta, baja)
JOIN estancia e ON e.nombre = v.estancia
CROSS JOIN hoy;

-- Horarios de los ultimos 3 dias (hoy, ayer y antier), turno matutino
INSERT INTO horario (id_personal, id_turno, id_sala, fecha)
SELECT p.id, t.id, s.id, hoy.d - dias.n
FROM (VALUES
    ('Arcoíris', 'Lucía Herrera', 'Lactantes'),
    ('Arcoíris', 'Sofía Ramírez', 'Lactantes'),
    ('Arcoíris', 'Ana Morales', 'Lactantes'),
    ('Arcoíris', 'Daniela Cruz', 'Maternal'),
    ('Arcoíris', 'Elena Torres', 'Maternal'),
    ('Los Girasoles', 'Marta Soto', 'Exploradores'),
    ('Los Girasoles', 'Rosa Díaz', 'Exploradores'),
    ('Los Girasoles', 'Pilar Vega', 'Exploradores'),
    ('Pequeños Pasos', 'Paola Luna', 'Caminadores'),
    ('Pequeños Pasos', 'Irene Campos', 'Caminadores')
) AS v(estancia, persona, sala)
JOIN estancia e ON e.nombre = v.estancia
JOIN personal p ON p.nombre = v.persona AND p.estancia_id = e.id
JOIN sala s ON s.nombre = v.sala AND s.estancia_id = e.id
JOIN turno t ON t.nombre = 'Matutino'
CROSS JOIN hoy
CROSS JOIN generate_series(0, 2) AS dias(n);

-- Asistencia: hoy Arcoiris/Lactantes queda con 1 de 2 minimos (alerta de personal insuficiente),
-- Arcoiris/Maternal y Girasoles completas, Pequenos Pasos aun sin reportar (pendiente).
-- Ayer y antier todo el personal asistio; la salida de hoy queda pendiente.
INSERT INTO asistencia (id_personal, id_encargado, id_turno, id_sala, fecha, hora_entrada, hora_salida, estatus)
SELECT p.id, u.id, t.id, s.id, hoy.d - dias.n,
       CASE WHEN v.estatus = 'FALTA' AND dias.n = 0 THEN NULL ELSE v.entrada::time END,
       CASE WHEN dias.n > 0 THEN '16:03'::time ELSE NULL END,
       CASE WHEN dias.n > 0 THEN 'PRESENTE' ELSE v.estatus END
FROM (VALUES
    ('Arcoíris', 'Lucía Herrera', 'Lactantes', 'coordinadora.arcoiris@sonrisas.example', '07:58', 'PRESENTE'),
    ('Arcoíris', 'Sofía Ramírez', 'Lactantes', 'coordinadora.arcoiris@sonrisas.example', '07:55', 'FALTA'),
    ('Arcoíris', 'Ana Morales', 'Lactantes', 'coordinadora.arcoiris@sonrisas.example', '07:50', 'FALTA'),
    ('Arcoíris', 'Daniela Cruz', 'Maternal', 'coordinadora.arcoiris@sonrisas.example', '08:14', 'RETARDO'),
    ('Arcoíris', 'Elena Torres', 'Maternal', 'coordinadora.arcoiris@sonrisas.example', '07:50', 'PRESENTE'),
    ('Los Girasoles', 'Marta Soto', 'Exploradores', 'coordinadora.girasoles@sonrisas.example', '07:57', 'PRESENTE'),
    ('Los Girasoles', 'Rosa Díaz', 'Exploradores', 'coordinadora.girasoles@sonrisas.example', '07:59', 'PRESENTE'),
    ('Los Girasoles', 'Pilar Vega', 'Exploradores', 'coordinadora.girasoles@sonrisas.example', '08:00', 'PRESENTE')
) AS v(estancia, persona, sala, correo, entrada, estatus)
JOIN estancia e ON e.nombre = v.estancia
JOIN personal p ON p.nombre = v.persona AND p.estancia_id = e.id
JOIN sala s ON s.nombre = v.sala AND s.estancia_id = e.id
JOIN usuario u ON u.correo = v.correo
JOIN turno t ON t.nombre = 'Matutino'
CROSS JOIN hoy
CROSS JOIN generate_series(0, 2) AS dias(n);

-- Incidencias de ejemplo
INSERT INTO incidencia (id_personal, id_encargado, tipo, motivo, fecha)
SELECT p.id, u.id, v.tipo, v.motivo, hoy.d - v.dias
FROM (VALUES
    ('Arcoíris', 'Daniela Cruz', 'coordinadora.arcoiris@sonrisas.example', 'RETARDO', 'Transporte', 0),
    ('Arcoíris', 'Ana Morales', 'coordinadora.arcoiris@sonrisas.example', 'FALTA', 'Aviso de ausencia', 0),
    ('Los Girasoles', 'Pilar Vega', 'coordinadora.girasoles@sonrisas.example', 'INCIDENCIA', 'Cambio de sala por la mañana', 1)
) AS v(estancia, persona, correo, tipo, motivo, dias)
JOIN estancia e ON e.nombre = v.estancia
JOIN personal p ON p.nombre = v.persona AND p.estancia_id = e.id
JOIN usuario u ON u.correo = v.correo
CROSS JOIN hoy;
