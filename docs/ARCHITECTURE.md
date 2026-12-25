# Pace & Reset — Architecture

Pace & Reset is an Android app for tracking running, sleep and food, with an AI
assistant and a sleep-analysis agent. This document describes the system as it
is built today. Setup steps are in [docker-setup.md](docker-setup.md) and
[TEAM_GUIDE.md](TEAM_GUIDE.md).

## System overview

```mermaid
flowchart LR
    App["Android app<br/>Kotlin, XML, Retrofit"]
    API["ASP.NET Core Web API<br/>.NET 10, Dapper"]
    DB[("MySQL<br/>pace_and_reset")]
    Agent["Python service<br/>FastAPI: sleep agent + RAG"]
    Chroma[("ChromaDB<br/>PDF knowledge base")]
    Ollama["Ollama<br/>qwen3:1.7b, nomic-embed-text"]

    App -- "HTTP/JSON + JWT" --> API
    API -- "SQL" --> DB
    API -- "chat" --> Ollama
    API -- "/rag/retrieve, /analyse" --> Agent
    Agent -- "tool callbacks + user's JWT" --> API
    Agent -- "vector search" --> Chroma
    Agent -- "embeddings, tool calls" --> Ollama
```

- The app talks only to the .NET API. It never reaches MySQL, Ollama or the
  Python service directly.
- The .NET API owns identity, access control and all writes to MySQL.
- The emulator reaches the API at `http://10.0.2.2:5273/`.

## Components

| Folder | What it does | Main technology |
|--------|--------------|-----------------|
| `android/` | Four tabs: Overview, History, Food, Assistant | Kotlin, XML + ViewBinding, Retrofit, coroutines |
| `api/` | REST API, authentication, business rules | ASP.NET Core controllers, Dapper, MySqlConnector |
| `agent/` | Sleep-analysis agent; also hosts the RAG endpoint | FastAPI, httpx |
| `rag/` | PDF loading and retrieval | ChromaDB, `nomic-embed-text` embeddings |
| `database/` | Schema and migrations, applied in number order | MySQL 8.4 |

### API layers

Each feature follows the same path:

`Controller` (HTTP, validation) → `Service` (rules, SQL) → `Db` (connection) → MySQL

Food, for example, is `FoodController` → `FoodLogService` → `food_logs`.
`IChatProvider` separates chat logic from Ollama, so another provider can be
added without changing `ChatService`.

## Data model

```mermaid
erDiagram
    users ||--o{ sessions : has
    users ||--o{ activities : logs
    users ||--o{ food_logs : logs
    users ||--o{ chat_interactions : asks
    users ||--o{ sleep_recommendations : receives

    users {
        bigint id PK
        varchar email UK
        varchar display_name
        varchar password_hash
        varchar goal_type
        date race_date
        int sleep_target_minutes
    }
    sessions {
        bigint id PK
        char token UK
        bigint user_id FK
        datetime expires_at
        datetime revoked_at
    }
    activities {
        bigint id PK
        bigint user_id FK
        varchar type "run or sleep"
        date activity_date
        decimal distance_km "null for sleep"
        int duration_min
    }
    food_logs {
        bigint id PK
        bigint user_id FK
        date log_date
        varchar meal_type "breakfast, lunch, dinner, snack"
        varchar food_name
        varchar serving "optional"
        int calories
        decimal protein_g "optional"
        decimal carbs_g "optional"
        decimal fat_g "optional"
    }
    chat_interactions {
        bigint id PK
        bigint user_id FK
        text question
        mediumtext reply
        varchar model
    }
    sleep_recommendations {
        bigint id PK
        bigint user_id FK
        text analysis_summary
        text recommendation
        varchar model
        mediumtext tool_trace
    }
```

Tables also have a `created_at` column. Deleting a user deletes their rows
(`ON DELETE CASCADE`).

Food has its own table because its fields differ from runs and sleep. Runs and
sleep share `activities` because they differ only in distance.

## API surface

All routes except `/health` and `/auth/login` need `Authorization: Bearer <JWT>`.

| Area | Routes |
|------|--------|
| Health | `GET /health` |
| Auth | `POST /auth/login`, `POST /auth/logout` |
| Runs and sleep | `GET, POST /activities`; `GET, PUT, DELETE /activities/{id}` |
| Food log | `GET, POST /food`; `GET, PUT, DELETE /food/{id}`; `GET /food/summary` |
| Goal | `GET, PUT /goal` |
| Sleep | `GET /sleep/goal`, `PUT /sleep/target`, `GET /sleep/records`, `POST /sleep/recommendation`, `POST /sleep/analyse` |
| Assistant | `POST /chat` |

Request and response details are in [api/README.md](../api/README.md#endpoints).

## Key flows

### Logging food

```mermaid
sequenceDiagram
    participant App as Food tab
    participant API as FoodController / FoodLogService
    participant DB as MySQL
    App->>API: POST /food (JWT)
    API->>API: Validate token, session and fields
    API->>DB: INSERT INTO food_logs (user_id from the session)
    API-->>App: 201 created entry
    App->>API: GET /food?date= and GET /food/summary?date=
    API->>DB: Entries, and totals grouped by meal
    API-->>App: Entries and day summary
```

Missing macros are stored as `NULL` and count as 0 in the totals. The app shows
a dash when no entry recorded that macro.

### Asking the Assistant (RAG)

```mermaid
sequenceDiagram
    participant App as Assistant tab
    participant API as ChatService
    participant RAG as /rag/retrieve
    participant LLM as Ollama
    participant DB as MySQL
    App->>API: POST /chat (question)
    API->>RAG: Question
    RAG-->>API: Relevant PDF sections, or none
    API->>LLM: Question plus those sections
    LLM-->>API: Reply
    API->>DB: Save question and reply
    API-->>App: Reply
```

- Ordinary questions use up to three sections with a similarity of at least 0.65.
  Questions asking for a full 5K plan get the whole training guide.
- If RAG is unavailable, the Assistant still answers, without the PDFs.
- If Ollama is unavailable, the API returns `503` with `retryable: true` and
  saves nothing.

### Analysing sleep

1. The app calls `POST /sleep/analyse`.
2. The API passes the user's own JWT to the Python agent.
3. The model chooses tools to read the sleep target and records. Each tool call
   goes back through the API with that JWT, so ownership is checked every time.
4. Once both are read, a fixed policy in `agent/app.py` decides the outcome: it
   saves one recommendation if the average is below target with at least three
   records, and otherwise saves nothing.

## Security

- Passwords are hashed with PBKDF2 (`PasswordHasher`).
- Login issues a signed JWT that lasts 60 minutes. It carries a session id, so
  logging out rejects the token immediately.
- Every query is limited to the signed-in user. Another user's record returns
  `404`.
- SQL is parameterised through Dapper.
- Secrets come from user-secrets, environment variables or a git-ignored `.env`.
- The AI model never sees or supplies a user id.

## Known limitations

- The Assistant has no memory of earlier questions and cannot read the user's
  saved runs, sleep or food.
- The sleep agent stops after reading the data, so its advice usually comes from
  a fixed message, not the model.
- Overview shows only today's calories, not weekly food totals.
- There is no in-app registration; the API creates two demo accounts.
- The app uses plain HTTP to a local API. There is no cloud deployment.
