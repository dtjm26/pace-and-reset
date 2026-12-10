namespace PaceAndReset.Api.Services;

// Backend-configurable settings for the local Ollama server. Bound from the
// "Ollama" section of appsettings.json (overridable via environment variables
// like Ollama__Model). Defaults match the Milestone 3 target: qwen3:4b.
public sealed class OllamaOptions
{
    public const string SectionName = "Ollama";

    public string BaseUrl { get; set; } = "http://localhost:11434";
    public string Model { get; set; } = "qwen3:4b";
    public int TimeoutSeconds { get; set; } = 120;
}
