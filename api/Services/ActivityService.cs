using Dapper;
using MySqlConnector;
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
    SELECT id AS Id,
           user_id AS UserId,
           type AS Type,
           activity_date AS ActivityDate,
           start_at AS StartAt,
           end_at AS EndAt,
           distance_km AS DistanceKm,
           duration_min AS DurationMin,
           created_at AS CreatedAt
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

    public async Task<ActivityDto> CreateAsync(
    long userId,
    UpsertActivityRequest req,
    CancellationToken ct)
    {
        var (start, end, durationMin) =
            ActivityIntervalValidator.Validate(req);

        // Use the date the user selected for the start time.
        var date = req.StartAt!.Value.Date;
        var distance = req.Type == "run" ? req.DistanceKm : null;

        using var dbConn = await _db.OpenAsync(ct);
        var conn = (MySqlConnection)dbConn;

        await using var transaction =
            await conn.BeginTransactionAsync(System.Data.IsolationLevel.ReadCommitted, ct);

        // Serialize activity writes belonging to this user.
        await conn.QuerySingleAsync<long>(
            """
            SELECT id
            FROM users
            WHERE id = @userId
            FOR UPDATE
            """,
            new { userId },
            transaction);

        bool overlaps = await HasOverlapAsync(
            conn, transaction, userId, start, end);

        if (overlaps)
        {
            throw new ActivityValidationException(
                "This activity overlaps with an existing record. Please check the date and time.");
        }

        var id = await conn.ExecuteScalarAsync<long>(
            """
        INSERT INTO activities
            (user_id, type, activity_date,
             start_at, end_at, distance_km, duration_min)
        VALUES
            (@userId, @type, @date,
             @start, @end, @distance, @durationMin);

        SELECT LAST_INSERT_ID();
        """,
            new
            {
                userId,
                type = req.Type,
                date,
                start,
                end,
                distance,
                durationMin
            },
            transaction);

        await transaction.CommitAsync(ct);

        var created = await conn.QuerySingleAsync<Activity>(
            $"{SelectColumns} WHERE id = @id AND user_id = @userId",
            new { id, userId });

        return ToDto(created);
    }

    public async Task<ActivityDto?> UpdateAsync(
    long userId,
    long id,
    UpsertActivityRequest req,
    CancellationToken ct)
    {
        var (start, end, durationMin) =
            ActivityIntervalValidator.Validate(req);

        var date = req.StartAt!.Value.Date;
        var distance = req.Type == "run" ? req.DistanceKm : null;

        using var dbConn = await _db.OpenAsync(ct);
        var conn = (MySqlConnection)dbConn;

        await using var transaction =
            await conn.BeginTransactionAsync(System.Data.IsolationLevel.ReadCommitted, ct);

        await conn.QuerySingleAsync<long>(
            """
        SELECT id
        FROM users
        WHERE id = @userId
        FOR UPDATE
        """,
            new { userId },
            transaction);

        // Verify ownership before checking overlap.
        var exists = await conn.ExecuteScalarAsync<bool>(
            """
        SELECT EXISTS (
            SELECT 1
            FROM activities
            WHERE id = @id AND user_id = @userId
        )
        """,
            new { id, userId },
            transaction);

        if (!exists)
        {
            await transaction.RollbackAsync(ct);
            return null;
        }

        bool overlaps = await HasOverlapAsync(
            conn, transaction, userId, start, end, excludeId: id);

        if (overlaps)
        {
            throw new ActivityValidationException(
                "This activity overlaps with an existing record. Please check the date and time.");
        }

        await conn.ExecuteAsync(
            """
        UPDATE activities
        SET type = @type,
            activity_date = @date,
            start_at = @start,
            end_at = @end,
            distance_km = @distance,
            duration_min = @durationMin
        WHERE id = @id AND user_id = @userId
        """,
            new
            {
                id,
                userId,
                type = req.Type,
                date,
                start,
                end,
                distance,
                durationMin
            },
            transaction);

        await transaction.CommitAsync(ct);

        var updated = await conn.QuerySingleAsync<Activity>(
            $"{SelectColumns} WHERE id = @id AND user_id = @userId",
            new { id, userId });

        return ToDto(updated);
    }

    private static async Task<bool> HasOverlapAsync(
    MySqlConnection conn,
    MySqlTransaction transaction,
    long userId,
    DateTime start,
    DateTime end,
    long? excludeId = null)
    {
        const string sql = """
        SELECT EXISTS (
            SELECT 1
            FROM activities
            WHERE user_id = @userId
              AND start_at < @end
              AND end_at > @start
              AND (@excludeId IS NULL OR id <> @excludeId)
        )
        """;

        return await conn.ExecuteScalarAsync<bool>(
            sql,
            new { userId, start, end, excludeId },
            transaction);
    }

    // Returns true if a row owned by the user was deleted.
    public async Task<bool> DeleteAsync(
        long userId,
        long id,
        CancellationToken ct)
    {
        using var dbConn = await _db.OpenAsync(ct);
        var conn = (MySqlConnection)dbConn;

        await using var transaction =
            await conn.BeginTransactionAsync(System.Data.IsolationLevel.ReadCommitted, ct);

        // Lock the user's row to serialize activity writes.
        await conn.QuerySingleAsync<long>(
            """
        SELECT id
        FROM users
        WHERE id = @userId
        FOR UPDATE
        """,
            new { userId },
            transaction);

        // Delete only an activity belonging to this user.
        var affected = await conn.ExecuteAsync(
            """
        DELETE FROM activities
        WHERE id = @id AND user_id = @userId
        """,
            new { id, userId },
            transaction);

        await transaction.CommitAsync(ct);

        return affected > 0;
    }

    private static DateTimeOffset? ToUtcOffset(DateTime? value) =>
    value.HasValue
        ? new DateTimeOffset(
            DateTime.SpecifyKind(value.Value, DateTimeKind.Utc))
        : null;

    private static ActivityDto ToDto(Activity a) => new(
        a.Id,
        a.Type,
        DateOnly.FromDateTime(a.ActivityDate),
        a.DistanceKm,
        a.DurationMin,
        ToUtcOffset(a.StartAt),
        ToUtcOffset(a.EndAt),
        a.CreatedAt);
}