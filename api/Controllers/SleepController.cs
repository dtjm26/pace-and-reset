using Microsoft.AspNetCore.Mvc;
using Microsoft.Extensions.Options;
using PaceAndReset.Api.Models;
using PaceAndReset.Api.Services;

namespace PaceAndReset.Api.Controllers;

// Backs the Analyse My Sleep agent. Three of these endpoints are the agent's
// tools (get_sleep_goal, get_sleep_records, save_sleep_recommendation); one sets
// the user's editable nightly target; and POST /analyse kicks off the agent.
//
// Every action is [RequireSession] and scoped to CurrentUserId resolved from the
// authenticated session. The agent calls the tool endpoints back with the user's
// own bearer, so ownership is enforced here on every call. No endpoint ever reads
// a user id from the request body or the model — the model cannot reach another
// user's data.
[ApiController]
[Route("sleep")]
[RequireSession]
public sealed class SleepController : ControllerBase
{
    private readonly SleepService _sleep;
    private readonly SleepAgentService _agent;
    private readonly OllamaOptions _ollama;
    private readonly SleepAgentOptions _agentOptions;

    public SleepController(
        SleepService sleep, SleepAgentService agent,
        IOptions<OllamaOptions> ollama, IOptions<SleepAgentOptions> agentOptions)
    {
        _sleep = sleep;
        _agent = agent;
        _ollama = ollama.Value;
        _agentOptions = agentOptions.Value;
    }

    private long CurrentUserId =>
        (long)HttpContext.Items[RequireSessionAttribute.UserIdItemKey]!;

    // ---- Tool: get_sleep_goal ----
    // GET /sleep/goal -> { targetMinutes, goalType }
    [HttpGet("goal")]
    public async Task<IActionResult> GetGoal(CancellationToken ct)
        => Ok(await _sleep.GetGoalAsync(CurrentUserId, ct));

    // PUT /sleep/target { targetMinutes } -> updated goal. The user's chosen
    // nightly target (a personal demo target, not medical advice).
    [HttpPut("target")]
    public async Task<IActionResult> SetTarget([FromBody] UpdateSleepTargetRequest req, CancellationToken ct)
    {
        if (!ModelState.IsValid)
            return BadRequest(new { error = "targetMinutes must be between 60 and 1440." });

        return Ok(await _sleep.SetTargetAsync(CurrentUserId, req.TargetMinutes, ct));
    }

    // ---- Tool: get_sleep_records ----
    // GET /sleep/records?fromDate=yyyy-MM-dd&toDate=yyyy-MM-dd
    // Dates optional; the window and row count are clamped server-side so the
    // agent can request "more history" without ever pulling everything.
    [HttpGet("records")]
    public async Task<IActionResult> GetRecords(
        [FromQuery] DateOnly? fromDate, [FromQuery] DateOnly? toDate, CancellationToken ct)
        => Ok(await _sleep.GetRecordsAsync(CurrentUserId, fromDate, toDate, ct));

    // ---- Tool: save_sleep_recommendation ----
    // POST /sleep/recommendation { analysisSummary, recommendation, model?, toolTrace? }
    // General wellness only. The user id comes from the session, never the body.
    [HttpPost("recommendation")]
    public async Task<IActionResult> SaveRecommendation(
        [FromBody] SaveSleepRecommendationRequest req, CancellationToken ct)
    {
        if (!ModelState.IsValid)
            return BadRequest(new { error = "analysisSummary and recommendation are required (1 to 2000 characters)." });

        var model = string.IsNullOrWhiteSpace(req.Model) ? _ollama.Model : req.Model!;
        var saved = await _sleep.SaveRecommendationAsync(CurrentUserId, req, model, ct);
        return Ok(saved);
    }

    // ---- Orchestration: run one analysis ----
    // POST /sleep/analyse -> { status, summary, recommendation?, saved, toolCalls[], model }
    // Resolves the signed-in user, then hands the agent the user's own bearer and
    // an API callback base URL. The agent runs the bounded model/tool loop and
    // calls the tool endpoints above back as this same user.
    [HttpPost("analyse")]
    public async Task<IActionResult> Analyse(CancellationToken ct)
    {
        // The bearer the client sent is reused by the agent for tool callbacks.
        var authHeader = Request.Headers.Authorization.ToString();
        const string prefix = "Bearer ";
        if (!authHeader.StartsWith(prefix, StringComparison.OrdinalIgnoreCase))
            return Unauthorized(new { error = "Missing bearer token." });
        var bearer = authHeader.Substring(prefix.Length).Trim();

        // Callback base URL the agent uses for its tool calls. It must be
        // reachable from the agent process (loopback), so it comes from config —
        // NOT Request.Host, which for the Android emulator is 10.0.2.2.
        var apiBaseUrl = _agentOptions.CallbackBaseUrl;

        try
        {
            var result = await _agent.AnalyseAsync(apiBaseUrl, bearer, ct);
            return Ok(result);
        }
        catch (SleepAgentUnavailableException ex)
        {
            // 503 signals the app to show a retry message; the request is retryable.
            return StatusCode(StatusCodes.Status503ServiceUnavailable,
                new { error = ex.Message, retryable = true });
        }
    }
}
