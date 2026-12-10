using System.Data;
using MySqlConnector;

namespace PaceAndReset.Api.Data;

// Hands out open MySQL connections. One place owns the connection string so the
// rest of the code never sees credentials. Dapper extends IDbConnection, so
// callers just `using var conn = await _db.OpenAsync();` and run queries.
public sealed class Db
{
    private readonly string _connectionString;

    public Db(IConfiguration config)
    {
        _connectionString = config.GetConnectionString("MySql")
            ?? throw new InvalidOperationException(
                "Missing connection string 'ConnectionStrings:MySql'. " +
                "Set it via environment variable or user-secrets.");
    }

    public async Task<IDbConnection> OpenAsync(CancellationToken ct = default)
    {
        var conn = new MySqlConnection(_connectionString);
        await conn.OpenAsync(ct);
        return conn;
    }
}
