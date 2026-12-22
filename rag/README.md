# Pace & Reset — RAG Knowledge Base

**Author:** Nurulhafizah Haron
**Feature:** TS-114 — Retrieval-Augmented Generation (RAG)

## 1. Overview

The RAG implementation enhances the Pace & Reset AI Assistant by retrieving relevant information from a PDF knowledge base before generating responses.

Architecture:

```text
Android Application
        |
        v
ASP.NET Core API (ChatService)
        |
        v
FastAPI (/rag/retrieve)
        |
        +-- ChromaDB (Vector Database)
        |
        +-- Ollama (nomic-embed-text)
        |
        v
Ollama Chat Model (qwen3:1.7b)
        |
        v
MySQL Chat History + Android Response
```

RAG is integrated into the existing FastAPI Sleep Agent. The existing Sleep Analysis functionality remains available.

## 2. Knowledge Base

The knowledge base contains eight PDF documents in `rag/documents/`.

| PDF | Topic                                |
| --- | ------------------------------------ |
| 01  | Beginner running fundamentals        |
| 02  | Warm-up, cool-down and running form  |
| 03  | First 5K training plan               |
| 04  | Recovery, sleep and injury awareness |
| 05  | Training tracking and FAQs           |
| 06  | Nutrition fundamentals               |
| 07  | Singapore hawker food guide          |
| 08  | Food logging and portion estimation  |

The ingestion script extracts document sections, generates embeddings and stores them in ChromaDB.

Some non-instructional sections, such as bibliographies, are excluded from embedding.

## 3. Prerequisites

- Docker Desktop with Docker Compose
- Python 3.15
- Ollama
- `qwen3:1.7b` for chatbot generation
- `nomic-embed-text:latest` for embeddings
- Project environment variables configured according to the root `.env.example`

Do not commit passwords, JWT signing keys or the local `.env` file.

## 4. Local setup

Run commands from the repository root unless otherwise specified.

### 4.1 Install Ollama models

```cmd
ollama pull qwen3:1.7b
ollama pull nomic-embed-text
```

Verify:

```cmd
ollama list
```

### 4.2 Create ChromaDB volume

For a new installation:

```cmd
docker volume create pace_and_reset_chroma_data
```

The current Docker Compose configuration uses this external named volume.

### 4.3 Start Docker services

```cmd
docker compose -f compose.yaml up -d
```

Check:

```cmd
docker compose -f compose.yaml ps
```

Expected services:

- `mysql`
- `api`
- `sleep-agent`
- `chroma`

The existing MySQL volume and credentials must also be configured according to the team's Docker setup instructions.

### 4.4 Install Python dependencies

From the repository root:

```cmd
py -3.15 -m venv rag\.venv315
rag\.venv315\Scripts\python.exe -m pip install -r rag\requirements.txt
```

### 4.5 Initialize the knowledge base

The ingestion script uses Ollama and ChromaDB HTTP endpoints.

For host-based ingestion, ensure Ollama is reachable at `localhost:11434` and ChromaDB is reachable at `localhost:8000`.

The Compose-managed ChromaDB service currently exposes port 8000 internally, not to Windows. For initial ingestion, a temporary localhost-only port mapping or equivalent Docker-network access must be configured.

Once both services are accessible, run:

```cmd
rag\.venv315\Scripts\python.exe rag\ingest.py --all
```

This processes all eight PDFs.

**Important:** Full ingestion replaces existing chunks for each processed document. Avoid running it unnecessarily against an active knowledge base.

## 5. Updating one document

To update a specific PDF:

```cmd
rag\.venv315\Scripts\python.exe rag\ingest.py --file 07_singapore_hawker_food_guide.pdf
```

The filename must match an existing PDF in `rag/documents/` and have configured headings in `ingest.py`.

## 6. Verification

Verify the ASP.NET Core API:

```cmd
curl http://127.0.0.1:5273/health
```

Verify FastAPI through Docker:

```cmd
docker compose -f compose.yaml exec sleep-agent python -c "import httpx; print(httpx.get('http://127.0.0.1:8099/health').json())"
```

Verify the ChromaDB collection:

```cmd
docker compose -f compose.yaml exec sleep-agent python -c "import chromadb; c=chromadb.HttpClient(host='chroma',port=8000).get_collection('running_knowledge'); print('Vectors:',c.count())"
```

The current eight-document knowledge base contains 67 vectors. This count may change if documents or chunking rules are updated.

Test RAG retrieval:

```cmd
docker compose -f compose.yaml exec sleep-agent python -c "import httpx; r=httpx.post('http://127.0.0.1:8099/rag/retrieve',json={'question':'How many calories are in chicken rice?'},timeout=120); print(r.status_code); print(r.json().get('mode'))"
```

Expected: HTTP 200 with semantic retrieval.

## 7. Fallback behavior

When RAG retrieval is unavailable, the .NET chatbot falls back to its existing Ollama provider.

The user can still receive an AI-generated answer, but that answer is not grounded in retrieved PDF knowledge.

The original question and generated reply are stored in MySQL.

## 8. Troubleshooting

**ChromaDB connection refused:** Confirm that the ChromaDB container is running and that the configured hostname and port are reachable from the process performing ingestion or retrieval.

**Ollama model missing:** Run `ollama list` and pull the required model.

**Collection not found or empty:** Initialize the knowledge base using `ingest.py --all`.

**Unexpected retrieval results:** Check the source documents, section headings, embedding model and retrieval configuration.

**Docker volume warning:** Existing named volumes may have been created by another Compose project. Follow the team's Docker setup instructions and never delete existing volumes without confirming their contents.

**Do not use `docker compose down -v` when preserving database data.**

## 9. Testing completed

The following tests were completed during TS-114 development:

- Semantic retrieval for running and nutrition questions
- Full eight-week 5K training-plan retrieval
- Out-of-scope retrieval handling
- ASP.NET Core chatbot integration
- Postman authenticated chatbot requests
- MySQL chat-history persistence
- Android Assistant end-to-end testing
- RAG connection-failure fallback
- Existing Sleep Analysis regression testing

## 10. Current limitations

- The ingestion script requires configured document headings.
- Full ingestion replaces existing document chunks rather than performing an atomic database update.
- The ingestion script uses host-based connection settings.
- A fresh ChromaDB installation requires initial ingestion.
- Retrieval quality depends on the source documents and embedding model.
- RAG fallback responses are not guaranteed to be grounded in the knowledge base.
