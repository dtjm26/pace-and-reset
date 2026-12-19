# ==========================================================
# Pace & Reset - FastAPI Sleep Agent
# Python 3.15, Linux ARM64 / AMD64
#
# Author: Syahmul
# ==========================================================

FROM python:3.15-slim

WORKDIR /app

# Avoid unnecessary Python cache files and buffered logs.
ENV PYTHONDONTWRITEBYTECODE=1
ENV PYTHONUNBUFFERED=1

# Copy dependency definitions first for build caching.
COPY requirements.txt ./

# Install pinned Python dependencies.
# Prefer binary wheels rather than compiling native packages.
RUN python -m pip install \
    --no-cache-dir \
    --only-binary=:all: \
    -r requirements.txt

# Copy the FastAPI application.
COPY app.py ./

# Run as a non-root user.
RUN useradd --create-home --uid 10001 appuser
USER appuser

EXPOSE 8099

# Listen on all container interfaces so Docker networking works.
CMD ["python", "-m", "uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8099"]
