namespace PaceAndReset.Api.Services;

// Backend-configurable JWT settings, bound from the "Jwt" config section.
// SigningKey must come from user-secrets or an environment variable, never from
// a committed file. Issuer/Audience identify this local CA build.
public sealed class JwtOptions
{
    public const string SectionName = "Jwt";

    public string Issuer { get; set; } = "pace-and-reset";
    public string Audience { get; set; } = "pace-and-reset-app";
    public string SigningKey { get; set; } = "";   // set via user-secrets / env
    public int ExpiryMinutes { get; set; } = 60;    // short-lived token
}
