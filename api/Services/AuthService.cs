using System.Security.Cryptography;
using Dapper;
using PaceAndReset.Api.Data;
using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

// Login, logout, and token resolution. Sessions are opaque random tokens stored
// server-side with an expiry and a revoke flag (not JWT). This is the "simple
// expiring, revocable server-side session" for Milestone 1.
public sealed class AuthService
{
    private readonly Db _db;
    private readonly PasswordHashing _passwords;
    private readonly TimeSpan _sessionLifetime = TimeSpan.FromDays(7);

    public AuthService(Db db, PasswordHashing passwords)
    {
        _db = db;
        _passwords = passwords;
    }

    // Returns a new session token on success, or null if credentials are wrong.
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

        var token = NewToken();
        var expiresAt = DateTime.UtcNow.Add(_sessionLifetime);

        await conn.ExecuteAsync(
            """
            INSERT INTO sessions (token, user_id, expires_at)
            VALUES (@token, @userId, @expiresAt)
            """,
            new { token, userId = user.Id, expiresAt });

        return new LoginResponse(token, expiresAt,
            new UserDto(user.Id, user.Email, user.DisplayName));
    }

    // Resolves a bearer token to a user id, or null if missing/expired/revoked.
    public async Task<long?> ResolveUserIdAsync(string token, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(token)) return null;

        using var conn = await _db.OpenAsync(ct);
        var userId = await conn.QuerySingleOrDefaultAsync<long?>(
            """
            SELECT user_id FROM sessions
            WHERE token = @token
              AND revoked_at IS NULL
              AND expires_at > UTC_TIMESTAMP()
            """,
            new { token });

        return userId;
    }

    public async Task LogoutAsync(string token, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        await conn.ExecuteAsync(
            "UPDATE sessions SET revoked_at = UTC_TIMESTAMP() WHERE token = @token AND revoked_at IS NULL",
            new { token });
    }

    private static string NewToken()
    {
        // 32 random bytes -> 64 hex chars, matches CHAR(64) column.
        var bytes = RandomNumberGenerator.GetBytes(32);
        return Convert.ToHexString(bytes).ToLowerInvariant();
    }
}
