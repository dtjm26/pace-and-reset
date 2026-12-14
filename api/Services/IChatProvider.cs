namespace PaceAndReset.Api.Services;

// Author: Syahmul
// Stage: OpenRouter Migration - Phase 1
//
// Common contract for AI chat providers.
//
// Ollama and OpenRouter will implement this interface.
// The rest of the application should not depend on
// provider-specific request or response formats.
public interface IChatProvider
{
    Task<ChatProviderResult> GenerateAsync(
        string question,
        CancellationToken cancellationToken);
}

// A provider-independent response.
//
// The actual model name is returned so ChatService
// can preserve the existing database model tracking.
public sealed record ChatProviderResult(
    string Reply,
    string Model);
