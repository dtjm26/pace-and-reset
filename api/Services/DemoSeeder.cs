using Dapper;
using PaceAndReset.Api.Data;

namespace PaceAndReset.Api.Services;

// Seeds the demo accounts on startup if they do not already exist. Registration
// is out of scope, so this is how the test accounts appear.
//
// Demo credentials (test-only):
//   demo@paceandreset.app     / Demo1234!   -> "Demo Runner"  (owns the M1 runs)
//   demo2@paceandreset.app    / Demo5678!   -> "Second User"  (for ownership checks)
public sealed class DemoSeeder
{
    public const string DemoEmail = "demo@paceandreset.app";
    public const string DemoPassword = "Demo1234!";
    public const string DemoDisplayName = "Demo Runner";

    public const string Demo2Email = "demo2@paceandreset.app";
    public const string Demo2Password = "Demo5678!";
    public const string Demo2DisplayName = "Second User";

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
        await SeedUserAsync(conn, DemoEmail, DemoDisplayName, DemoPassword);
        await SeedUserAsync(conn, Demo2Email, Demo2DisplayName, Demo2Password);
    }

    private async Task SeedUserAsync(System.Data.IDbConnection conn, string email, string displayName, string password)
    {
        var exists = await conn.ExecuteScalarAsync<long>(
            "SELECT COUNT(*) FROM users WHERE email = @email", new { email });

        if (exists > 0)
        {
            _log.LogInformation("Demo user already present: {Email}", email);
            return;
        }

        var hash = _passwords.Hash(password);
        await conn.ExecuteAsync(
            """
            INSERT INTO users (email, display_name, password_hash)
            VALUES (@email, @displayName, @hash)
            """,
            new { email, displayName, hash });

        _log.LogInformation("Seeded demo user {Email} (password hashed with PBKDF2).", email);
    }
}
