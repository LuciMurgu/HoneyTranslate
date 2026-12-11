# Honey Translate API. Built for Google Cloud Run, runs anywhere Docker does.
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1
WORKDIR /srv

COPY pyproject.toml ./
COPY honey_core ./honey_core
COPY app ./app
RUN pip install . && useradd --uid 10001 --no-create-home honey
USER honey

# Cloud Run sets $PORT. Proxy headers give the real client IP for rate limits.
ENV PORT=8080 HONEY_TRUST_PROXY=1 HONEY_REPORTS_PATH=-
CMD ["sh", "-c", "uvicorn app.main:app --host 0.0.0.0 --port ${PORT} --proxy-headers --forwarded-allow-ips='*'"]
