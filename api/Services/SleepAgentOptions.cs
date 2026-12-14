namespace PaceAndReset.Api.Services;

// Backend-configurable settings for the local Python/FastAPI sleep agent. Bound
// from the "SleepAgent" section of appsettings.json (overridable via environment
// variables like SleepAgent__BaseUrl). The agent runs on localhost next to the
// API; this is a local service-to-service link, never exposed to the client.
public sealed class SleepAgentOptions
{
    public const string SectionName = "SleepAgent";

    public string BaseUrl { get; set; } = "http://localhost:8099";
    public int TimeoutSeconds { get; set; } = 240;

    // The base URL the agent should use for its tool callbacks into this API.
    // It must be reachable FROM the agent process (same host), so it is a local
    // loopback address — NOT the Host header of the incoming request, which for
    // the Android emulator is 10.0.2.2 and is not reachable from the host.
    public string CallbackBaseUrl { get; set; } = "http://localhost:5273";
}
