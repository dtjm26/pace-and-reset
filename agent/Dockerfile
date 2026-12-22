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

# ---------------------------------------------------------
# INSTALL SLEEP AGENT AND RAG DEPENDENCIES
# Original Sleep Agent: Syahmul
# RAG integration: Nurulhafizah Haron
# ---------------------------------------------------------
# Copy dependency definitions first for build caching.
COPY agent/requirements.txt ./agent-requirements.txt
COPY rag/requirements.txt ./rag-requirements.txt

# Install pinned Python dependencies.
# Prefer binary wheels rather than compiling native packages.
RUN python -m pip install \
    --no-cache-dir \
    --only-binary=:all: \
    -r agent-requirements.txt \
    -r rag-requirements.txt


# ---------------------------------------------------------
# COPY APPLICATION CODE
# Original Sleep Agent: Syahmul
# RAG integration: Nurulhafizah Haron
# ---------------------------------------------------------
# Copy the FastAPI application.
# Keep the existing Sleep Agent as the main application.
COPY agent/app.py ./app.py

# Include the RAG package for semantic retrieval.
COPY rag/ ./rag/

# Run as a non-root user.
RUN useradd --create-home --uid 10001 appuser
USER appuser

EXPOSE 8099

# Listen on all container interfaces so Docker networking works.
CMD ["python", "-m", "uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8099"]
