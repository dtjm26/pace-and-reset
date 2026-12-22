// ---------------------------------------------------------
// PACE & RESET - RAG RETRIEVAL CLIENT
// Author: Nurulhafizah Haron
//
// Purpose:
// Retrieve relevant wellness knowledge from FastAPI.
// This service does not access user-specific MySQL records.
// ---------------------------------------------------------

using System.Net.Http.Json;
using System.Text.Json.Serialization;

namespace PaceAndReset.Api.Services;

public sealed class RagRetrievalService
{
    private readonly HttpClient _http;
    private readonly ILogger<RagRetrievalService> _logger;

    public RagRetrievalService(
        HttpClient http,
        ILogger<RagRetrievalService> logger)
    {
        _http = http;
        _logger = logger;
    }

    public async Task<string?> RetrieveContextAsync(
        string question,
        CancellationToken ct)
    {
        try
        {
            using var response = await _http.PostAsJsonAsync(
                "/rag/retrieve",
                new { question },
                ct);

            if (!response.IsSuccessStatusCode)
            {
                _logger.LogWarning(
                    "RAG service returned HTTP {StatusCode}",
                    (int)response.StatusCode);

                return null;
            }

            var result = await response.Content
                .ReadFromJsonAsync<RagResponse>(
                    cancellationToken: ct);

            if (result is null ||
                result.Mode == "no_relevant_context" ||
                string.IsNullOrWhiteSpace(result.Context))
            {
                return null;
            }

            return result.Context;
        }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested)
        {
            _logger.LogWarning("RAG retrieval timed out.");
            return null;
        }
        catch (HttpRequestException ex)
        {
            _logger.LogWarning(
                "RAG retrieval unavailable: {ErrorType}",
                ex.GetType().Name);

            return null;
        }
    }

    private sealed record RagResponse(
        [property: JsonPropertyName("mode")]
        string Mode,

        [property: JsonPropertyName("context")]
        string Context);
}