"""
Pace & Reset — "Analyse My Sleep" tool-calling agent (local, FastAPI + Ollama).

This is a small local service that sits next to the .NET API. The .NET API has
already authenticated the user and resolved who they are; it calls this agent
with the user's own bearer token and the API's callback base URL. The agent then
runs a bounded model/tool loop against the local Ollama model (qwen3:4b):

  * It gives the model three tools — get_sleep_goal, get_sleep_records,
    save_sleep_recommendation — and lets the MODEL decide which to call and in
    what order. There is no hard-coded tool sequence.
  * Each tool call is executed by calling the .NET API's /sleep/* endpoints back
    with the forwarded bearer, so the .NET side re-checks ownership on every
    call. The model never sees or supplies a user id; it can only ever act as
    the signed-in user.
  * The loop is capped (MAX_TOOL_ROUNDS). At most ONE recommendation is saved
    per analysis — a second save attempt in the same run is refused, so a retry
    cannot create duplicates.
  * The agent is general-wellness only: the save tool stores a single wellness
    suggestion. There is no tool to change goals/settings, set reminders, send
    notifications, or give diagnosis/treatment.

Identity, access, and the database all stay on the .NET side. This service holds
no credentials and talks only to localhost (Ollama + the API callback).

Author: Aufa, Hafizah
"""
from __future__ import annotations

import json
import logging
from typing import Any, Optional

import httpx
from fastapi import FastAPI
from pydantic import BaseModel
import os
import time

logging.basicConfig(level=logging.INFO)
log = logging.getLogger("sleep-agent")

# Allow Docker Compose to override the Ollama endpoint.
# Keep localhost as the default for native development.
OLLAMA_URL = os.getenv(
    "OLLAMA_URL",
    "http://localhost:11434/api/chat"
)

MAX_TOOL_ROUNDS = 6          # hard cap on model<->tool round trips
OLLAMA_TIMEOUT = 180.0       # seconds for a single model call
API_TIMEOUT = 20.0           # seconds for a single tool callback

app = FastAPI(title="Pace & Reset Sleep Agent")

# ---------------------------------------------------------
# RAG ROUTER INTEGRATION
# Author: Nurulhafizah Haron
#
# Register RAG retrieval alongside the existing Sleep
# Analysis endpoints without changing their behaviour.
# ---------------------------------------------------------
from rag.router import router as rag_router

app.include_router(rag_router)

# ---- request/response contract with the .NET API ----

class AnalyseRequest(BaseModel):
    api_base_url: str
    bearer_token: str
    model: str


class ToolCall(BaseModel):
    tool: str
    arguments: str
    result: str


class AnalyseResult(BaseModel):
    status: str                      # saved | no_action | insufficient_data | unavailable
    summary: str
    recommendation: Optional[str] = None
    saved: bool = False
    model: str
    tool_calls: list[ToolCall] = []


# ---- the system prompt that defines the agent's job and guardrails ----

SYSTEM_PROMPT = (
    "You are a sleep-analysis assistant inside a running and sleep tracking app. "
    "Your job: look at the signed-in user's own sleep data against the nightly "
    "target THEY chose, then decide whether to save ONE short general-wellness "
    "suggestion.\n\n"
    "You have three tools:\n"
    "  - get_sleep_goal(): the user's chosen nightly target (minutes) and running goal.\n"
    "  - get_sleep_records(from_date?, to_date?): the user's recent sleep records. "
    "Dates are optional ISO yyyy-mm-dd; omit them for the default recent window. "
    "If the data looks too sparse, you may call it again with an earlier from_date "
    "to pull more history.\n"
    "  - save_sleep_recommendation(analysis_summary, recommendation): save ONE "
    "general-wellness suggestion for the user.\n\n"
    "Rules you MUST follow:\n"
    "  1. Always base your reasoning on the tools' real data. Call get_sleep_goal "
    "and get_sleep_records before deciding.\n"
    "  2. Compare the user's average sleep to THEIR target. If they are clearly "
    "below target, save exactly ONE short, encouraging, general-wellness "
    "recommendation (e.g. a consistent bedtime, a wind-down routine). If they are "
    "meeting or exceeding their target, DO NOT save anything — just briefly say "
    "they are on track.\n"
    "  3. If there is too little sleep data to judge (for example fewer than 3 "
    "records even after looking further back), DO NOT save anything. Explain that "
    "there isn't enough data yet and suggest logging more sleep.\n"
    "  4. Save at most ONE recommendation, ever, per analysis.\n"
    "  5. General wellness only. Never diagnose, never recommend treatment or "
    "medication, never change goals/settings/reminders. This target is the user's "
    "own choice, not medical advice.\n\n"
    "When you are done, reply with a short plain-language summary for the user."
)

# Tool schemas advertised to the model. The MODEL picks which to call.
TOOLS = [
    {
        "type": "function",
        "function": {
            "name": "get_sleep_goal",
            "description": "Get the signed-in user's chosen nightly sleep target (minutes) and running goal.",
            "parameters": {"type": "object", "properties": {}},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_sleep_records",
            "description": (
                "Get the signed-in user's recent sleep records (date and duration in minutes). "
                "Optionally pass from_date/to_date as yyyy-mm-dd to widen or narrow the window; "
                "omit them for the default recent window."
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "from_date": {"type": "string", "description": "Start date yyyy-mm-dd (optional)."},
                    "to_date": {"type": "string", "description": "End date yyyy-mm-dd (optional)."},
                },
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "save_sleep_recommendation",
            "description": (
                "Save exactly ONE short general-wellness recommendation for the user. "
                "Only call this when the user is below their chosen target and there is enough data."
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "analysis_summary": {"type": "string", "description": "Short plain-language summary of the sleep analysis."},
                    "recommendation": {"type": "string", "description": "One short general-wellness suggestion."},
                },
                "required": ["analysis_summary", "recommendation"],
            },
        },
    },
]


# ---- tool implementations: call the .NET API back as the signed-in user ----

async def _call_api(client: httpx.AsyncClient, method: str, path: str,
                    bearer: str, **kwargs) -> httpx.Response:
    headers = {"Authorization": f"Bearer {bearer}"}
    return await client.request(method, path, headers=headers, timeout=API_TIMEOUT, **kwargs)


async def run_tool(client: httpx.AsyncClient, base_url: str, bearer: str,
                   model: str, name: str, args: dict[str, Any],
                   save_state: dict[str, Any], policy_state: dict[str, Any]) -> str:
    """Execute one tool call and return a compact JSON string the model can read."""
    if name == "get_sleep_goal":
        r = await _call_api(client, "GET", f"{base_url}/sleep/goal", bearer)
        r.raise_for_status()
        data = r.json()
        policy_state["goal"] = data
        return json.dumps(data)

    if name == "get_sleep_records":
        params = {}
        if args.get("from_date"):
            params["fromDate"] = args["from_date"]
        if args.get("to_date"):
            params["toDate"] = args["to_date"]
        r = await _call_api(client, "GET", f"{base_url}/sleep/records", bearer, params=params)
        r.raise_for_status()
        data = r.json()
        policy_state["records"] = data
        return json.dumps(data)

    if name == "save_sleep_recommendation":
        # Enforce at-most-one save per analysis, regardless of the model.
        if save_state["saved"]:
            return json.dumps({"saved": False, "reason": "A recommendation was already saved for this analysis."})
        # Server-side policy is authoritative: refuse to save when the real data
        # says the user is meeting their target or there is too little data.
        decision = _policy_decision(policy_state)
        if not decision["should_save"]:
            return json.dumps({"saved": False, "reason": decision["refuse_reason"]})
        body = {
            "analysisSummary": (args.get("analysis_summary") or "").strip()[:2000],
            "recommendation": (args.get("recommendation") or "").strip()[:2000],
            "model": model,
            "toolTrace": save_state.get("trace_json", ""),
        }
        if not body["analysisSummary"] or not body["recommendation"]:
            return json.dumps({"saved": False, "reason": "Both analysis_summary and recommendation are required."})
        r = await _call_api(client, "POST", f"{base_url}/sleep/recommendation", bearer, json=body)
        r.raise_for_status()
        saved = r.json()
        save_state["saved"] = True
        save_state["recommendation"] = body["recommendation"]
        return json.dumps({"saved": True, "id": saved.get("id")})

    return json.dumps({"error": f"unknown tool {name}"})



async def call_ollama(client: httpx.AsyncClient, model: str, messages: list[dict]) -> dict:

    # Preserve the original request behavior for diagnosis.
    payload = {
        "model": model,
        "stream": False,
        "think": False,
        "messages": messages,
        "tools": TOOLS
    }

    r = await client.post(
        OLLAMA_URL,
        json=payload,
        timeout=OLLAMA_TIMEOUT
    )

    r.raise_for_status()
    data = r.json()

    # Ollama reports durations in nanoseconds.
    log.info(
        "PERF OLLAMA model=%s load=%.2fs "
        "prompt=%.2fs generation=%.2fs "
        "prompt_tokens=%s generated_tokens=%s "
        "done_reason=%s",
        model,
        data.get("load_duration", 0) / 1e9,
        data.get("prompt_eval_duration", 0) / 1e9,
        data.get("eval_duration", 0) / 1e9,
        data.get("prompt_eval_count"),
        data.get("eval_count"),
        data.get("done_reason")
    )

    message = data.get("message") or {}

    log.info(
        "PERF MODEL_OUTPUT tool_calls=%d "
        "content_present=%s thinking_present=%s",
        len(message.get("tool_calls") or []),
        bool(message.get("content")),
        bool(message.get("thinking"))
    )

    return message



def strip_think(text: str) -> str:
    """qwen3 may wrap private reasoning in <think>...</think> or stray tags; drop them."""
    import re
    # Remove <think>...</think> and any other simple xml-ish wrapper tags the
    # model sometimes emits (e.g. <summary>...</summary>), keeping inner text.
    text = re.sub(r"(?is)<think>.*?</think>", "", text)
    text = re.sub(r"(?is)</?summary>", "", text)
    return text.strip()


@app.get("/health")
async def health() -> dict:
    return {"status": "ok"}


@app.post("/analyse", response_model=AnalyseResult)
async def analyse(req: AnalyseRequest) -> AnalyseResult:
    analysis_start = time.perf_counter()

    base_url = req.api_base_url.rstrip("/")
    messages: list[dict] = [
        {"role": "system", "content": SYSTEM_PROMPT},
        {"role": "user", "content": "Please analyse my recent sleep against my target and act per your rules."},
    ]
    trace: list[ToolCall] = []
    # save_state tracks the single-save guard; policy_state records what the real
    # tool data says so the agent (not the model's whim) is authoritative on
    # whether a recommendation should be persisted.
    save_state: dict[str, Any] = {"saved": False, "recommendation": None, "trace_json": ""}
    policy_state: dict[str, Any] = {"goal": None, "records": None}

    try:
        async with httpx.AsyncClient() as client:
            final_text = ""
            for _round in range(MAX_TOOL_ROUNDS):
                llm_start = time.perf_counter()

                msg = await call_ollama(client, req.model, messages)

                # Measures the duration of each model request.
                llm_elapsed = time.perf_counter() - llm_start

                log.info(
                    "PERF LLM round=%d duration=%.2fs",
                    _round + 1,
                    llm_elapsed
                )
                
                tool_calls = msg.get("tool_calls") or []
                content = strip_think(msg.get("content") or "")

                if not tool_calls:
                    # Model is done; its content is the summary.
                    final_text = content
                    break

                # Record the assistant turn (with its tool calls) in the history.
                messages.append({"role": "assistant", "content": msg.get("content") or "", "tool_calls": tool_calls})

                for tc in tool_calls:
                    fn = tc.get("function", {})
                    name = fn.get("name", "")
                    raw_args = fn.get("arguments", {})
                    args = raw_args if isinstance(raw_args, dict) else _safe_json(raw_args)

                    # Keep the running trace available for the save tool to persist.
                    save_state["trace_json"] = json.dumps(
                        [t.model_dump() for t in trace], ensure_ascii=False)

                    tool_start = time.perf_counter()

                    result = await run_tool(
                        client, base_url, req.bearer_token, req.model,
                        name, args, save_state, policy_state)

                    # This records whether the model supplied date filters
                    if name == "get_sleep_records":
                        records_data = policy_state.get("records") or {}

                        log.info(
                            "PERF RECORDS count=%s returned=%d "
                            "from_date_provided=%s to_date_provided=%s",
                            records_data.get("totalCount"),
                            len(records_data.get("records") or []),
                            bool(args.get("from_date")),
                            bool(args.get("to_date"))
                        )


                    # Measures tool execution without exposing the JWT or tool result.
                    tool_elapsed = time.perf_counter() - tool_start

                    log.info(
                        "PERF TOOL name=%s duration=%.2fs",
                        name,
                        tool_elapsed
                    )
                    
                    trace.append(ToolCall(tool=name, arguments=json.dumps(args, ensure_ascii=False), result=result))
                    messages.append({"role": "tool", "content": result})

                # Latency guard: once the model has gathered both the goal and the
                # records, we have everything the policy needs. Finish here with
                # the deterministic policy instead of spending another slow model
                # round on a narrative turn. The model still chose the tools; we
                # just stop asking it once the data is in.
                if policy_state.get("goal") is not None and policy_state.get("records") is not None:
                    final_text = strip_think(msg.get("content") or "")
                    break
            else:
                # Loop cap hit without a final plain answer; summarise what we have.
                final_text = "Analysis stopped after reaching the tool-call limit."

            # Deterministic safety net runs in one place for both the normal and
            # the recovery paths (see _finish_with_policy).
            result = await _finish_with_policy(
                client, base_url, req, trace,
                save_state, policy_state, final_text
            )

            log.info(
                "PERF ANALYSIS total=%.2fs status=%s "
                "tool_calls=%d",
                time.perf_counter() - analysis_start,
                result.status,
                len(result.tool_calls)
            )

            return result
    except httpx.HTTPError as ex:
        # If a model round hiccuped (e.g. Ollama slow -> ReadTimeout) but we
        # already pulled the goal and records, we can still finish correctly:
        # apply the same deterministic save policy and return a real result
        # instead of failing. This keeps "below target -> saves" reliable.
        if policy_state.get("goal") is not None and policy_state.get("records") is not None:
            log.info("analyse recovering after model error (%r); applying policy", ex)
            try:
                return await _finish_with_policy(
                    None, base_url, req, trace, save_state, policy_state)
            except httpx.HTTPError as ex2:
                log.warning("recovery save failed: %r", ex2)
        log.warning("analyse failed before data was available: %r", ex)
        # Surface as a 502 the .NET side maps to a retryable 503.
        from fastapi import HTTPException
        raise HTTPException(status_code=502, detail=f"agent/model error: {ex}") from ex


"""
    Apply the deterministic save policy and build the result. The model chose
    which tools to call; whether a recommendation is PERSISTED follows the real
    data policy:
        below target + enough data  -> exactly one recommendation saved
        target met                  -> never saved
        too little data             -> never saved
    Used by both the normal end-of-loop path and the recovery path, so the
    outcome is identical regardless of model mood or a late model timeout.
    """
async def _finish_with_policy(client: Optional[httpx.AsyncClient], base_url: str,
                              req: "AnalyseRequest", trace: list[ToolCall],
                              save_state: dict[str, Any], policy_state: dict[str, Any],
                              final_text: str = "") -> AnalyseResult:

    
    # Required tool data must exist before evaluating sleep history.
    # Missing tool results are an analysis failure, not evidence that
    # the user has insufficient sleep records.
    if (
        policy_state.get("goal") is None
        or policy_state.get("records") is None
    ):
        from fastapi import HTTPException

        log.warning(
            "Sleep analysis unavailable: required tool data missing. "
            "goal_retrieved=%s records_retrieved=%s",
            policy_state.get("goal") is not None,
            policy_state.get("records") is not None
        )

        raise HTTPException(
            status_code=503,
            detail="Required sleep data could not be retrieved. Please retry."
        )

    
    decision = _policy_decision(policy_state)
    summary = final_text or decision["default_summary"]

    if decision["should_save"] and not save_state["saved"]:
        rec_text = _extract_recommendation(final_text) or decision["default_recommendation"]
        save_state["trace_json"] = json.dumps(
            [t.model_dump() for t in trace], ensure_ascii=False)
        args = {"analysis_summary": summary, "recommendation": rec_text}

        async def _do(c: httpx.AsyncClient) -> str:
            return await run_tool(
                c, base_url, req.bearer_token, req.model,
                "save_sleep_recommendation", args, save_state, policy_state)

        if client is not None:
            saved_result = await _do(client)
        else:
            async with httpx.AsyncClient() as fresh:
                saved_result = await _do(fresh)

        trace.append(ToolCall(
            tool="save_sleep_recommendation",
            arguments=json.dumps(args, ensure_ascii=False),
            result=saved_result))

    return AnalyseResult(
        status=_derive_status(save_state, policy_state),
        summary=summary,
        recommendation=save_state["recommendation"],
        saved=save_state["saved"],
        model=req.model,
        tool_calls=trace,
    )


def _safe_json(raw: Any) -> dict:
    if isinstance(raw, dict):
        return raw
    try:
        return json.loads(raw)
    except Exception:
        return {}


MIN_RECORDS = 3   # fewer than this is "too little data to judge"


def _policy_decision(policy_state: dict) -> dict:
    """
    Decide, from the REAL tool data, whether a recommendation should be saved.
    Returns should_save plus default texts and a refusal reason. This is the
    agent's authoritative policy; the model still chooses which tools to call.
    """
    goal = policy_state.get("goal") or {}
    records_data = policy_state.get("records") or {}
    target = int(goal.get("targetMinutes", 0) or 0)
    records = records_data.get("records") or []
    total = int(records_data.get("totalCount", len(records)) or 0)

    if target <= 0 or total < MIN_RECORDS or not records:
        return {
            "should_save": False,
            "refuse_reason": "Not enough sleep data yet to make a recommendation.",
            "default_summary": (
                "There isn't enough sleep data yet to analyse against your target. "
                "Log a few more nights of sleep and try again."),
            "default_recommendation": "",
        }

    avg = sum(int(r.get("durationMin", 0)) for r in records) / len(records)
    hh, mm = int(avg // 60), int(avg % 60)
    th, tm = target // 60, target % 60

    if avg < target:
        return {
            "should_save": True,
            "refuse_reason": "",
            "default_summary": (
                f"Your recent average sleep is about {hh}h {mm:02d}m, below your "
                f"chosen target of {th}h {tm:02d}m."),
            "default_recommendation": (
                "Aim for a consistent bedtime and a short wind-down routine "
                "(dim lights, no screens) to add 30–60 minutes of sleep."),
        }

    return {
        "should_save": False,
        "refuse_reason": "The user is meeting their chosen sleep target; no recommendation needed.",
        "default_summary": (
            f"Your recent average sleep is about {hh}h {mm:02d}m, which meets your "
            f"chosen target of {th}h {tm:02d}m. Nice work — keep it up."),
        "default_recommendation": "",
    }


def _extract_recommendation(text: str) -> str:
    """Best-effort: use the model's own summary text as the recommendation body."""
    text = (text or "").strip()
    return text[:2000]


def _derive_status(save_state: dict, policy_state: dict) -> str:
    if save_state["saved"]:
        return "saved"
    decision = _policy_decision(policy_state)
    records_data = policy_state.get("records") or {}
    total = int(records_data.get("totalCount", 0) or 0)
    goal = policy_state.get("goal") or {}
    if not policy_state.get("goal") or total < MIN_RECORDS:
        return "insufficient_data"
    return "no_action"
