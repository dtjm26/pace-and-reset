using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Serialization;
using Microsoft.Extensions.Options;

namespace PaceAndReset.Api.Services;

// Author: Syahmul
// Implements the shared IChatProvider contract using local Ollama.
//
// Extracted from ChatService so that the existing Ollama behavior
// can be preserved while adding other providers such as OpenRouter.
public sealed class OllamaChatProvider : IChatProvider
{
    // Original wellness prompt from ChatService.
    // General running, sleep, food, and wellness guidance only.
    // Explicitly avoids diagnoses and treatment recommendations.
    private const string SystemPrompt =
        "You are a friendly wellness assistant inside a running, sleep and food tracking app. " +
        "Give brief, practical, general guidance about running, sleep, food and nutrition, and everyday wellness. " +
        "You cannot see the user's saved runs, sleep or food entries. If asked about them, say so and " +
        "point to the Overview, History or Food tab. " +
        "Do not diagnose medical conditions and do not recommend specific treatments or medications. " +
        "If a question needs medical attention, suggest seeing a qualified professional. " +
        "Keep answers concise and encouraging.";

    private readonly HttpClient _http;
    private readonly OllamaOptions _options;
    private readonly ILogger<OllamaChatProvider> _log;

    public OllamaChatProvider(
        HttpClient http,
        IOptions<OllamaOptions> options,
        ILogger<OllamaChatProvider> log)
    {
        _http = http;
        _options = options.Value;
        _log = log;
    }

    // Sends the question to Ollama and returns the generated reply.
    // The user's stored records are NOT attached to the prompt.
    public async Task<ChatProviderResult> GenerateAsync(
        string question,
        CancellationToken cancellationToken)
    {
        var reply = await CallOllamaAsync(question, cancellationToken);

        if (string.IsNullOrWhiteSpace(reply))
            throw new ChatUnavailableException(
                "The assistant returned an empty reply.");

        return new ChatProviderResult(reply, _options.Model);
    }

    private async Task<string> CallOllamaAsync(
        string question,
        CancellationToken ct)
    {
        
        // Send a concise, non-thinking request to Ollama.
        // This applies only to the normal Assistant chatbot.
        // The Python sleep agent is not modified.
        var payload = new OllamaChatRequest(
            Model: _options.Model,
            Stream: false,
            Think: false,
            Options: new OllamaGenerationOptions(
                NumPredict: 500 //Xin Xian: Increase limit to avoid truncated responses.
            ),
            Messages: new[]
            {
                new OllamaMessage("system", SystemPrompt),
                new OllamaMessage("user", question)
            }
        );


        HttpResponseMessage response;

        try
        {
            response = await _http.PostAsJsonAsync("/api/chat", payload, ct);
        }
        catch (TaskCanceledException ex) when (!ct.IsCancellationRequested)
        {
            // HttpClient.Timeout elapsed (model too slow / not loaded).
            throw new ChatUnavailableException(
                "The assistant timed out. Please try again.", ex);
        }
        catch (HttpRequestException ex)
        {
            // Ollama not reachable (server stopped, wrong base URL).
            throw new ChatUnavailableException(
                "The assistant service is unavailable. Please try again.", ex);
        }

        using (response)
        {
            if (!response.IsSuccessStatusCode)
            {
                // Do not log raw provider response bodies.
                // They may contain sensitive or unexpected content.
                _log.LogWarning(
                    "Ollama returned HTTP {Status}",
                    (int)response.StatusCode);

                throw new ChatUnavailableException(
                    "The assistant service returned an error. Please try again.");
            }

            OllamaChatResponse? parsed;

            try
            {
                parsed = await response.Content
                    .ReadFromJsonAsync<OllamaChatResponse>(
                        cancellationToken: ct);
            }
            catch (JsonException ex)
            {
                throw new ChatUnavailableException(
                    "The assistant returned an unexpected response. Please try again.",
                    ex);
            }


            // Log Ollama's built-in performance metrics if available.
            if (parsed is not null)
            {
                double loadSeconds =
                    parsed.LoadDuration / 1_000_000_000.0;

                double promptSeconds =
                    parsed.PromptEvalDuration / 1_000_000_000.0;

                double generationSeconds =
                    parsed.EvalDuration / 1_000_000_000.0;

                double tokensPerSecond =
                    generationSeconds > 0
                        ? parsed.EvalCount / generationSeconds
                        : 0;

                _log.LogInformation(
                    "PERF OLLAMA CHAT load={Load:F2}s " +
                    "prompt={Prompt:F2}s generation={Generation:F2}s " +
                    "prompt_tokens={PromptTokens} " +
                    "generated_tokens={GeneratedTokens} " +
                    "tokens_per_second={TokensPerSecond:F2}",
                    loadSeconds,
                    promptSeconds,
                    generationSeconds,
                    parsed.PromptEvalCount,
                    parsed.EvalCount,
                    tokensPerSecond
                );
            }


            return CleanReply(parsed?.Message?.Content ?? "");
        }
    }

    //Author: Xin Xian
    //edited to remove the <think> tag from the response, since Ollama's thinking model sometimes omits the opening tag.
    
    // qwen3 is a "thinking" model. Its reasoning ends with </think>, but the
    // opening <think> is often missing from the output (the chat template can
    // supply it), so keep only what follows the last closing tag.
    private static string CleanReply(string raw)
    {
        const string close = "</think>";

        var end = raw.LastIndexOf(
            close,
            StringComparison.OrdinalIgnoreCase);

        if (end >= 0)
            raw = raw[(end + close.Length)..];

        return raw.Trim();
    }

    // ---- Ollama wire types (local to this provider) ----

    
private sealed record OllamaChatRequest(
    [property: JsonPropertyName("model")]
    string Model,

    [property: JsonPropertyName("stream")]
    bool Stream,

    [property: JsonPropertyName("think")]
    bool Think,

    [property: JsonPropertyName("options")]
    OllamaGenerationOptions Options,

    [property: JsonPropertyName("messages")]
    IReadOnlyList<OllamaMessage> Messages
);

// Limit generated tokens to avoid excessively long responses.
private sealed record OllamaGenerationOptions(
    [property: JsonPropertyName("num_predict")]
    int NumPredict
);


    private sealed record OllamaMessage(
        [property: JsonPropertyName("role")] string Role,
        [property: JsonPropertyName("content")] string Content);

    
    // This allows .NET to deserialize Ollama's built-in performance metrics.
    private sealed record OllamaChatResponse(
        [property: JsonPropertyName("message")]
        OllamaMessage? Message,

        [property: JsonPropertyName("load_duration")]
        long LoadDuration,

        [property: JsonPropertyName("prompt_eval_duration")]
        long PromptEvalDuration,

        [property: JsonPropertyName("eval_duration")]
        long EvalDuration,

        [property: JsonPropertyName("prompt_eval_count")]
        int PromptEvalCount,

        [property: JsonPropertyName("eval_count")]
        int EvalCount
    );

}
