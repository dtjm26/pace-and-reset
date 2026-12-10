using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Serialization;
using Dapper;
using Microsoft.Extensions.Options;
using PaceAndReset.Api.Data;
using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

// Thrown when the model call fails (Ollama down, timeout, bad response). The
// controller turns this into a clear, retryable error for the app.
public sealed class ChatUnavailableException : Exception
{
    public ChatUnavailableException(string message, Exception? inner = null)
        : base(message, inner) { }
}

// Calls the local Ollama server to answer a wellness question, then stores the
// successful exchange under the user. The controller stays small; the model
// call and persistence live here.
public sealed class ChatService
{
    // Short system prompt: general running, sleep, and wellness guidance only.
    // Explicitly avoids diagnoses and treatment recommendations.
    private const string SystemPrompt =
        "You are a friendly wellness assistant inside a running and sleep tracking app. " +
        "Give brief, practical, general guidance about running, sleep, and everyday wellness. " +
        "Do not diagnose medical conditions and do not recommend specific treatments or medications. " +
        "If a question needs medical attention, suggest seeing a qualified professional. " +
        "Keep answers concise and encouraging.";

    private readonly HttpClient _http;
    private readonly OllamaOptions _options;
    private readonly Db _db;
    private readonly ILogger<ChatService> _log;

    public ChatService(HttpClient http, IOptions<OllamaOptions> options, Db db, ILogger<ChatService> log)
    {
        _http = http;
        _options = options.Value;
        _db = db;
        _log = log;
    }

    // Sends the question to Ollama and, on success, saves and returns the reply.
    // The user's stored records are NOT attached to the prompt.
    public async Task<ChatResponse> AskAsync(long userId, string question, CancellationToken ct)
    {
        var reply = await CallOllamaAsync(question, ct);

        if (string.IsNullOrWhiteSpace(reply))
            throw new ChatUnavailableException("The assistant returned an empty reply.");

        await SaveAsync(userId, question, reply, _options.Model, ct);
        return new ChatResponse(reply, _options.Model);
    }

    private async Task<string> CallOllamaAsync(string question, CancellationToken ct)
    {
        // Ollama's /api/chat with "stream": false returns the whole reply at once.
        var payload = new OllamaChatRequest(
            Model: _options.Model,
            Stream: false,
            Messages: new[]
            {
                new OllamaMessage("system", SystemPrompt),
                new OllamaMessage("user", question)
            });

        HttpResponseMessage response;
        try
        {
            response = await _http.PostAsJsonAsync("/api/chat", payload, ct);
        }
        catch (TaskCanceledException ex) when (!ct.IsCancellationRequested)
        {
            // HttpClient.Timeout elapsed (model too slow / not loaded).
            throw new ChatUnavailableException("The assistant timed out. Please try again.", ex);
        }
        catch (HttpRequestException ex)
        {
            // Ollama not reachable (server stopped, wrong base URL).
            throw new ChatUnavailableException("The assistant service is unavailable. Please try again.", ex);
        }

        if (!response.IsSuccessStatusCode)
        {
            var body = await response.Content.ReadAsStringAsync(ct);
            _log.LogWarning("Ollama returned {Status}: {Body}", (int)response.StatusCode, body);
            throw new ChatUnavailableException("The assistant service returned an error. Please try again.");
        }

        OllamaChatResponse? parsed;
        try
        {
            parsed = await response.Content.ReadFromJsonAsync<OllamaChatResponse>(cancellationToken: ct);
        }
        catch (JsonException ex)
        {
            throw new ChatUnavailableException("The assistant returned an unexpected response. Please try again.", ex);
        }

        return CleanReply(parsed?.Message?.Content ?? "");
    }

    private async Task SaveAsync(long userId, string question, string reply, string model, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        await conn.ExecuteAsync(
            """
            INSERT INTO chat_interactions (user_id, question, reply, model)
            VALUES (@userId, @question, @reply, @model)
            """,
            new { userId, question, reply, model });
    }

    // qwen3 is a "thinking" model that may wrap private reasoning in <think>...</think>.
    // Strip that so the user sees only the answer.
    private static string CleanReply(string raw)
    {
        const string open = "<think>";
        const string close = "</think>";
        var start = raw.IndexOf(open, StringComparison.OrdinalIgnoreCase);
        var end = raw.IndexOf(close, StringComparison.OrdinalIgnoreCase);
        if (start >= 0 && end > start)
            raw = raw.Remove(start, (end - start) + close.Length);
        return raw.Trim();
    }

    // ---- Ollama wire types (local to this service) ----

    private sealed record OllamaChatRequest(
        [property: JsonPropertyName("model")] string Model,
        [property: JsonPropertyName("stream")] bool Stream,
        [property: JsonPropertyName("messages")] IReadOnlyList<OllamaMessage> Messages);

    private sealed record OllamaMessage(
        [property: JsonPropertyName("role")] string Role,
        [property: JsonPropertyName("content")] string Content);

    private sealed record OllamaChatResponse(
        [property: JsonPropertyName("message")] OllamaMessage? Message);
}
