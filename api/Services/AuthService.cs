using System.IdentityModel.Tokens.Jwt;
using System.Security.Claims;
using System.Security.Cryptography;
using System.Text;
using Dapper;
using Microsoft.Extensions.Options;
using Microsoft.IdentityModel.Tokens;
using PaceAndReset.Api.Data;
using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

// Login, logout, and session revocation.
//
// Milestone 5: after password verification we still create a server-side session
// row (the revocation store), but the token returned to the client is now a
// SIGNED JWT. The JWT carries:
//   sub = user id, sid = the session row's opaque token, plus iss/aud/exp.
// Protected endpoints validate the JWT signature/issuer/audience/expiry (via the
// JwtBearer middleware) and then check that the sid session is still active here,
// so logout invalidates the JWT immediately even before it expires.
public sealed class AuthService
{
    private readonly Db _db;
    private readonly PasswordHashing _passwords;
    private readonly JwtOptions _jwt;
    private readonly TimeSpan _sessionLifetime = TimeSpan.FromDays(7);

    public AuthService(Db db, PasswordHashing passwords, IOptions<JwtOptions> jwt)
    {
        _db = db;
        _passwords = passwords;
        _jwt = jwt.Value;
    }

    // Claim name that holds the server-side session id (the sessions.token value).
    public const string SessionIdClaim = "sid";

    // Returns a signed JWT on success, or null if credentials are wrong.
    public async Task<LoginResponse?> LoginAsync(string email, string password, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);

        var user = await conn.QuerySingleOrDefaultAsync<User>(
            """
            SELECT id AS Id, email AS Email, display_name AS DisplayName,
                   password_hash AS PasswordHash, created_at AS CreatedAt
            FROM users WHERE email = @email
            """,
            new { email });

        if (user is null || !_passwords.Verify(user.PasswordHash, password))
            return null;

        // Server-side session row = the revocation anchor for this JWT.
        var sessionId = NewSessionId();
        var sessionExpiresAt = DateTime.UtcNow.Add(_sessionLifetime);
        await conn.ExecuteAsync(
            """
            INSERT INTO sessions (token, user_id, expires_at)
            VALUES (@sessionId, @userId, @sessionExpiresAt)
            """,
            new { sessionId, userId = user.Id, sessionExpiresAt });

        // The JWT is short-lived; the session row can outlive it but logout revokes it.
        var jwtExpiresAt = DateTime.UtcNow.AddMinutes(_jwt.ExpiryMinutes);
        var jwt = CreateJwt(user.Id, sessionId, jwtExpiresAt);

        return new LoginResponse(jwt, jwtExpiresAt,
            new UserDto(user.Id, user.Email, user.DisplayName));
    }

    // Confirms a session id (the sid claim) is still active: exists, not revoked,
    // not past the session expiry. Returns the owning user id, or null.
    public async Task<long?> ResolveActiveSessionUserAsync(string sessionId, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(sessionId)) return null;

        using var conn = await _db.OpenAsync(ct);
        return await conn.QuerySingleOrDefaultAsync<long?>(
            """
            SELECT user_id FROM sessions
            WHERE token = @sessionId
              AND revoked_at IS NULL
              AND expires_at > UTC_TIMESTAMP()
            """,
            new { sessionId });
    }

    // Revokes the session behind a JWT so the same token is rejected immediately.
    public async Task LogoutAsync(string sessionId, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        await conn.ExecuteAsync(
            "UPDATE sessions SET revoked_at = UTC_TIMESTAMP() WHERE token = @sessionId AND revoked_at IS NULL",
            new { sessionId });
    }

    private string CreateJwt(long userId, string sessionId, DateTime expiresUtc)
    {
        var key = new SymmetricSecurityKey(Encoding.UTF8.GetBytes(_jwt.SigningKey));
        var creds = new SigningCredentials(key, SecurityAlgorithms.HmacSha256);

        var claims = new[]
        {
            new Claim(JwtRegisteredClaimNames.Sub, userId.ToString()),
            new Claim(SessionIdClaim, sessionId),
            new Claim(JwtRegisteredClaimNames.Jti, Guid.NewGuid().ToString())
        };

        var token = new JwtSecurityToken(
            issuer: _jwt.Issuer,
            audience: _jwt.Audience,
            claims: claims,
            expires: expiresUtc,
            signingCredentials: creds);

        return new JwtSecurityTokenHandler().WriteToken(token);
    }

    private static string NewSessionId()
    {
        // 32 random bytes -> 64 hex chars, matches the sessions.token CHAR(64) column.
        var bytes = RandomNumberGenerator.GetBytes(32);
        return Convert.ToHexString(bytes).ToLowerInvariant();
    }
}
