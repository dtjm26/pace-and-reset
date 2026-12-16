# Pace & Reset — Sleep Agent (local)

A small local FastAPI service that runs the **"Analyse My Sleep"** tool-calling
agent against the local Ollama model (`qwen3:4b`). It sits next to the .NET API
on `localhost` and is never exposed to the Android client.

## Where it fits

```
Android app  ──(JWT)──►  .NET API  ──(JWT + callback URL)──►  Sleep Agent (this)
                            ▲                                      │
                            └───────── tool callbacks (JWT) ───────┘
                                       GET  /sleep/goal
                                       GET  /sleep/records
                                       POST /sleep/recommendation
                                                 │
                                                 ▼
                                          Ollama qwen3:4b
```

* The **.NET API owns identity, access, and the database.** It authenticates the
  user, then calls this agent with the *user's own* bearer token and the API's
  callback base URL.
* This agent runs a **bounded model/tool loop**. The **model chooses** which of
  the three tools to call and in what order — there is no hard-coded sequence.
* Each tool call is executed by calling the API's `/sleep/*` endpoints back with
  the forwarded bearer, so the API re-checks ownership on every call. **The model
  never sees or supplies a user id**; it can only act as the signed-in user.
* The loop is capped (`MAX_TOOL_ROUNDS`). **At most one recommendation is saved
  per analysis** — a second save attempt in the same run is refused, so a retry
  cannot create duplicates.
* **General wellness only.** The save tool stores one wellness suggestion. There
  is no tool to change goals/settings, set reminders/notifications, or give
  diagnosis/treatment.

## Run it

Use **Python 3.15.3**, the version verified for this setup. Check
`python3.15 --version` before creating the environment. If you already have
an older `.venv`, keep it separate and create `.venv315` with Python 3.15.

```bash
cd agent
python3.15 -m venv .venv315
.venv315/bin/python -m pip install -r requirements.txt
.venv315/bin/python -m pip check
.venv315/bin/python -m uvicorn app:app --host 127.0.0.1 --port 8099
```

The API reaches it at `http://localhost:8099` (configurable via the `SleepAgent`
section of `api/appsettings.json` or the `SleepAgent__BaseUrl` env var).

`GET /health` returns `{"status":"ok"}`.
