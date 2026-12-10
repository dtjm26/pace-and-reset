using Dapper;
using PaceAndReset.Api.Data;
using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

// Reads and writes runs, always scoped to a specific user id so one user can
// never see another's data.
public sealed class RunService
{
    private readonly Db _db;

    public RunService(Db db) => _db = db;

    public async Task<IReadOnlyList<RunDto>> ListForUserAsync(long userId, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var runs = await conn.QueryAsync<Run>(
            """
            SELECT id AS Id, user_id AS UserId, run_date AS RunDate,
                   distance_km AS DistanceKm, duration_min AS DurationMin,
                   created_at AS CreatedAt
            FROM runs
            WHERE user_id = @userId
            ORDER BY run_date DESC, id DESC
            """,
            new { userId });

        return runs.Select(ToDto).ToList();
    }

    public async Task<RunDto> CreateAsync(long userId, CreateRunRequest req, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var runDate = req.Date.ToDateTime(TimeOnly.MinValue);

        var id = await conn.ExecuteScalarAsync<long>(
            """
            INSERT INTO runs (user_id, run_date, distance_km, duration_min)
            VALUES (@userId, @runDate, @distanceKm, @durationMin);
            SELECT LAST_INSERT_ID();
            """,
            new { userId, runDate, distanceKm = req.DistanceKm, durationMin = req.DurationMin });

        var created = await conn.QuerySingleAsync<Run>(
            """
            SELECT id AS Id, user_id AS UserId, run_date AS RunDate,
                   distance_km AS DistanceKm, duration_min AS DurationMin,
                   created_at AS CreatedAt
            FROM runs WHERE id = @id
            """,
            new { id });

        return ToDto(created);
    }

    private static RunDto ToDto(Run r) => new(
        r.Id,
        DateOnly.FromDateTime(r.RunDate),
        r.DistanceKm,
        r.DurationMin,
        r.CreatedAt);
}
