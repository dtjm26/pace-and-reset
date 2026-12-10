using Dapper;
using PaceAndReset.Api.Data;
using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

// CRUD for activities (runs and sleep). Every query is scoped to a user id so
// one user can never read, update, or delete another user's records. Update and
// delete use "WHERE id = @id AND user_id = @userId" and report whether a row was
// actually affected, which the controller turns into 404 for a wrong owner.
public sealed class ActivityService
{
    private readonly Db _db;

    public ActivityService(Db db) => _db = db;

    private const string SelectColumns =
        """
        SELECT id AS Id, user_id AS UserId, type AS Type, activity_date AS ActivityDate,
               distance_km AS DistanceKm, duration_min AS DurationMin, created_at AS CreatedAt
        FROM activities
        """;

    // type == null => all; otherwise "run" or "sleep".
    public async Task<IReadOnlyList<ActivityDto>> ListForUserAsync(long userId, string? type, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var rows = await conn.QueryAsync<Activity>(
            $"""
            {SelectColumns}
            WHERE user_id = @userId
              AND (@type IS NULL OR type = @type)
            ORDER BY activity_date DESC, id DESC
            """,
            new { userId, type });

        return rows.Select(ToDto).ToList();
    }

    public async Task<ActivityDto?> GetForUserAsync(long userId, long id, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var row = await conn.QuerySingleOrDefaultAsync<Activity>(
            $"{SelectColumns} WHERE id = @id AND user_id = @userId",
            new { id, userId });

        return row is null ? null : ToDto(row);
    }

    public async Task<ActivityDto> CreateAsync(long userId, UpsertActivityRequest req, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var date = req.Date.ToDateTime(TimeOnly.MinValue);
        var distance = req.Type == "run" ? req.DistanceKm : null;

        var id = await conn.ExecuteScalarAsync<long>(
            """
            INSERT INTO activities (user_id, type, activity_date, distance_km, duration_min)
            VALUES (@userId, @type, @date, @distance, @durationMin);
            SELECT LAST_INSERT_ID();
            """,
            new { userId, type = req.Type, date, distance, durationMin = req.DurationMin });

        var created = await conn.QuerySingleAsync<Activity>(
            $"{SelectColumns} WHERE id = @id",
            new { id });

        return ToDto(created);
    }

    // Returns the updated row, or null if no row with that id belongs to the user.
    public async Task<ActivityDto?> UpdateAsync(long userId, long id, UpsertActivityRequest req, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var date = req.Date.ToDateTime(TimeOnly.MinValue);
        var distance = req.Type == "run" ? req.DistanceKm : null;

        var affected = await conn.ExecuteAsync(
            """
            UPDATE activities
            SET type = @type, activity_date = @date, distance_km = @distance, duration_min = @durationMin
            WHERE id = @id AND user_id = @userId
            """,
            new { id, userId, type = req.Type, date, distance, durationMin = req.DurationMin });

        if (affected == 0) return null;

        var updated = await conn.QuerySingleAsync<Activity>(
            $"{SelectColumns} WHERE id = @id",
            new { id });

        return ToDto(updated);
    }

    // Returns true if a row owned by the user was deleted.
    public async Task<bool> DeleteAsync(long userId, long id, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var affected = await conn.ExecuteAsync(
            "DELETE FROM activities WHERE id = @id AND user_id = @userId",
            new { id, userId });

        return affected > 0;
    }

    private static ActivityDto ToDto(Activity a) => new(
        a.Id,
        a.Type,
        DateOnly.FromDateTime(a.ActivityDate),
        a.DistanceKm,
        a.DurationMin,
        a.CreatedAt);
}
