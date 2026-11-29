UTILIZAR EL SIGUIENTE COMANDO EN LA CARPETA DE API PARA MONTAR EL SERVICIO
uvicorn main:app --host 0.0.0.0 --port 8000 --reload 
DESPUES HACER PARA LA BASE DE DATOS (Solo la primera vez)
docker compose up -d --build
