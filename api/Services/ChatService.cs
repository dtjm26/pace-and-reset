using Dapper;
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

// Author: Syahmul
// Coordinates AI generation and stores successful exchanges under the user.
//
// Provider-specific HTTP communication now lives in IChatProvider
// implementations such as OllamaChatProvider.
//
// The controller stays small: it validates input and the session,
// then hands the question to ChatService.
//
// The user's stored records are NOT attached to the prompt.
public sealed class ChatService
{
    private readonly IChatProvider _provider;
    private readonly Db _db;

    public ChatService(IChatProvider provider, Db db)
    {
        _provider = provider;
        _db = db;
    }

    // Sends the question to the configured AI provider and,
    // on success, saves and returns the reply.
    public async Task<ChatResponse> AskAsync(
        long userId,
        string question,
        CancellationToken ct)
    {
        // STEP 1: Ask the selected provider to generate a reply.
        var result = await _provider.GenerateAsync(question, ct);

        // STEP 2: Reject empty responses.
        // Never save an empty AI reply to MySQL.
        if (string.IsNullOrWhiteSpace(result.Reply))
        {
            throw new ChatUnavailableException(
                "The assistant returned an empty reply.");
        }

        // STEP 3: Preserve the existing database behavior.
        await SaveAsync(
            userId,
            question,
            result.Reply,
            result.Model,
            ct);

        // STEP 4: Preserve the Android response contract:
        // { reply, model }
        return new ChatResponse(result.Reply, result.Model);
    }

    // Stores a successful exchange under the authenticated user.
    // This SQL statement is unchanged from the original implementation.
    private async Task SaveAsync(
        long userId,
        string question,
        string reply,
        string model,
        CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);

        await conn.ExecuteAsync(
            """
            INSERT INTO chat_interactions (user_id, question, reply, model)
            VALUES (@userId, @question, @reply, @model)
            """,
            new { userId, question, reply, model });
    }
}