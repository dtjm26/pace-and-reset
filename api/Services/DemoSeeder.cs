using Dapper;
using PaceAndReset.Api.Data;

namespace PaceAndReset.Api.Services;

// Seeds the demo account on startup if it does not already exist. Registration
// is out of scope for Milestone 1, so this is how the one test account appears.
// Demo credentials (test-only):
//   email:    demo@paceandreset.app
//   password: Demo1234!
public sealed class DemoSeeder
{
    public const string DemoEmail = "demo@paceandreset.app";
    public const string DemoPassword = "Demo1234!";
    public const string DemoDisplayName = "Demo Runner";

    private readonly Db _db;
    private readonly PasswordHashing _passwords;
    private readonly ILogger<DemoSeeder> _log;

    public DemoSeeder(Db db, PasswordHashing passwords, ILogger<DemoSeeder> log)
    {
        _db = db;
        _passwords = passwords;
        _log = log;
    }

    public async Task SeedAsync(CancellationToken ct = default)
    {
        using var conn = await _db.OpenAsync(ct);

        var exists = await conn.ExecuteScalarAsync<long>(
            "SELECT COUNT(*) FROM users WHERE email = @email", new { email = DemoEmail });

        if (exists > 0)
        {
            _log.LogInformation("Demo user already present: {Email}", DemoEmail);
            return;
        }

        var hash = _passwords.Hash(DemoPassword);
        await conn.ExecuteAsync(
            """
            INSERT INTO users (email, display_name, password_hash)
            VALUES (@email, @displayName, @hash)
            """,
            new { email = DemoEmail, displayName = DemoDisplayName, hash });

        _log.LogInformation("Seeded demo user {Email} (password hashed with PBKDF2).", DemoEmail);
    }
}
