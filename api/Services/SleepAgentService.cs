using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Serialization;
using Microsoft.Extensions.Options;
using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

// Thrown when the sleep agent service or the underlying model is unavailable.
// The controller turns this into a clear, retryable error for the app.
public sealed class SleepAgentUnavailableException : Exception
{
    public SleepAgentUnavailableException(string message, Exception? inner = null)
        : base(message, inner) { }
}

// Bridges the .NET API to the local Python/FastAPI sleep agent.
//
// Trust boundary: the API has already authenticated the request and resolved
// the signed-in user. It forwards the user's own bearer token and the API's
// callback base URL to the agent. The agent runs the bounded model/tool loop
// and calls the API's /sleep/* tool endpoints back with that same bearer, so
// ownership is re-checked by [RequireSession] on every tool call. The model
// never sees or supplies a user id; it can only act as the signed-in user.
public sealed class SleepAgentService
{
    private readonly HttpClient _http;
    private readonly OllamaOptions _ollama;
    private readonly ILogger<SleepAgentService> _log;

    public SleepAgentService(
        HttpClient http,
        IOptions<OllamaOptions> ollama,
        ILogger<SleepAgentService> log)
    {
        _http = http;
        _ollama = ollama.Value;
        _log = log;
    }

    // Runs one analysis for the signed-in user. apiBaseUrl is the public base
    // URL the agent should call back on (built from the incoming request);
    // bearerToken is the user's own JWT.
    public async Task<SleepAnalysisResultDto> AnalyseAsync(
        string apiBaseUrl, string bearerToken, CancellationToken ct)
    {
        var payload = new AgentRequest(apiBaseUrl, bearerToken, _ollama.Model);

        HttpResponseMessage response;
        try
        {
            response = await _http.PostAsJsonAsync("/analyse", payload, ct);
        }
        catch (TaskCanceledException ex) when (!ct.IsCancellationRequested)
        {
            throw new SleepAgentUnavailableException(
                "The sleep analysis timed out. Please try again.", ex);
        }
        catch (HttpRequestException ex)
        {
            throw new SleepAgentUnavailableException(
                "The sleep analysis service is unavailable. Please try again.", ex);
        }

        if (!response.IsSuccessStatusCode)
        {
            var body = await response.Content.ReadAsStringAsync(ct);
            _log.LogWarning("Sleep agent returned {Status}: {Body}", (int)response.StatusCode, body);
            throw new SleepAgentUnavailableException(
                "The sleep analysis service returned an error. Please try again.");
        }

        AgentResult? parsed;
        try
        {
            parsed = await response.Content.ReadFromJsonAsync<AgentResult>(cancellationToken: ct);
        }
        catch (JsonException ex)
        {
            throw new SleepAgentUnavailableException(
                "The sleep analysis returned an unexpected response. Please try again.", ex);
        }

        if (parsed is null)
            throw new SleepAgentUnavailableException("The sleep analysis returned no result.");

        var toolCalls = (parsed.ToolCalls ?? new List<AgentToolCall>())
            .Select(t => new ToolCallTraceDto(t.Tool ?? "", t.Arguments ?? "", t.Result ?? ""))
            .ToList();

        return new SleepAnalysisResultDto(
            Status: parsed.Status ?? "no_action",
            Summary: parsed.Summary ?? "",
            Recommendation: string.IsNullOrWhiteSpace(parsed.Recommendation) ? null : parsed.Recommendation,
            Saved: parsed.Saved,
            ToolCalls: toolCalls,
            Model: parsed.Model ?? _ollama.Model);
    }

    // ---- wire types to/from the Python agent ----

    private sealed record AgentRequest(
        [property: JsonPropertyName("api_base_url")] string ApiBaseUrl,
        [property: JsonPropertyName("bearer_token")] string BearerToken,
        [property: JsonPropertyName("model")] string Model);

    private sealed record AgentToolCall(
        [property: JsonPropertyName("tool")] string? Tool,
        [property: JsonPropertyName("arguments")] string? Arguments,
        [property: JsonPropertyName("result")] string? Result);

    private sealed record AgentResult(
        [property: JsonPropertyName("status")] string? Status,
        [property: JsonPropertyName("summary")] string? Summary,
        [property: JsonPropertyName("recommendation")] string? Recommendation,
        [property: JsonPropertyName("saved")] bool Saved,
        [property: JsonPropertyName("model")] string? Model,
        [property: JsonPropertyName("tool_calls")] List<AgentToolCall>? ToolCalls);
}
