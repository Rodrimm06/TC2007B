FROM python

WORKDIR /app

RUN pip install --no-cache-dir \
    sqlalchemy \
    psycopg2-binary \
    fastapi \
    prometheus-fastapi-instrumentator \
    uvicorn[standard] \
    PyJWT \
    bcrypt \
    python-dotenv \
    slowapi

COPY . /app

CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000"]
