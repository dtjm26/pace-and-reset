using Dapper;
using PaceAndReset.Api.Data;
using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

// Data layer behind the Analyse My Sleep agent's three tools plus the editable
// nightly target. Every method is scoped to a user id that the caller resolved
// from the authenticated session, so the model (and the Python agent) can never
// reach another user's data. The tool endpoints validate their own arguments;
// this service enforces the hard limits (date window, row cap) so a bad or
// over-broad request can never pull an unbounded amount of data.
public sealed class SleepService
{
    // Hard ceilings for get_sleep_records, independent of what the model asks.
    public const int DefaultWindowDays = 30;   // default look-back when no range is given
    public const int MaxWindowDays = 180;       // widest window the "more history" option allows
    public const int MaxRows = 120;             // never return more than this many rows

    // Users log sleep by Singapore date. Singapore is UTC+8 all year (no DST), so
    // a fixed offset is enough and needs no time zone database on the server.
    private static readonly TimeSpan SingaporeOffset = TimeSpan.FromHours(8);

    private readonly Db _db;

    public SleepService(Db db) => _db = db;

    // get_sleep_goal tool: the user's chosen nightly target + their running goal.
    public async Task<SleepGoalDto> GetGoalAsync(long userId, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var row = await conn.QuerySingleAsync<(int TargetMinutes, string GoalType)>(
            """
            SELECT sleep_target_minutes AS TargetMinutes, goal_type AS GoalType
            FROM users WHERE id = @userId
            """,
            new { userId });

        return new SleepGoalDto(row.TargetMinutes, row.GoalType);
    }

    // PUT /sleep/target: set the user's chosen nightly target (bounds checked by
    // the DTO; the column is NOT NULL so a value is always present).
    public async Task<SleepGoalDto> SetTargetAsync(long userId, int targetMinutes, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        await conn.ExecuteAsync(
            "UPDATE users SET sleep_target_minutes = @targetMinutes WHERE id = @userId",
            new { userId, targetMinutes });

        return await GetGoalAsync(userId, ct);
    }

    // get_sleep_records tool: the user's sleep records inside a bounded window.
    // from/to are optional; when omitted we look back DefaultWindowDays from
    // today (Singapore date). The window is clamped to MaxWindowDays and the result to MaxRows so
    // the agent can ask for "more history" without ever pulling everything.
    public async Task<SleepRecordsDto> GetRecordsAsync(
        long userId, DateOnly? from, DateOnly? to, CancellationToken ct)
    {
        // The UTC date is still yesterday until 8am in Singapore, which would drop
        // sleep logged this morning.
        var today = DateOnly.FromDateTime(DateTimeOffset.UtcNow.ToOffset(SingaporeOffset).DateTime);
        var toDate = to ?? today;
        var fromDate = from ?? toDate.AddDays(-DefaultWindowDays);

        // Normalise a reversed range and clamp the window width.
        if (fromDate > toDate) (fromDate, toDate) = (toDate, fromDate);
        if (toDate.DayNumber - fromDate.DayNumber > MaxWindowDays)
            fromDate = toDate.AddDays(-MaxWindowDays);

        var fromDt = fromDate.ToDateTime(TimeOnly.MinValue);
        var toDt = toDate.ToDateTime(TimeOnly.MaxValue);

        using var conn = await _db.OpenAsync(ct);

        var total = await conn.ExecuteScalarAsync<int>(
            """
            SELECT COUNT(*) FROM activities
            WHERE user_id = @userId AND type = 'sleep'
              AND activity_date BETWEEN @fromDt AND @toDt
            """,
            new { userId, fromDt, toDt });

        var rows = await conn.QueryAsync<(DateTime ActivityDate, int DurationMin)>(
            """
            SELECT activity_date AS ActivityDate, duration_min AS DurationMin
            FROM activities
            WHERE user_id = @userId AND type = 'sleep'
              AND activity_date BETWEEN @fromDt AND @toDt
            ORDER BY activity_date DESC, id DESC
            LIMIT @limit
            """,
            new { userId, fromDt, toDt, limit = MaxRows });

        var records = rows
            .Select(r => new SleepRecordDto(DateOnly.FromDateTime(r.ActivityDate), r.DurationMin))
            .ToList();

        return new SleepRecordsDto(records, records.Count, total, total > records.Count);
    }

    // How long a just-saved recommendation suppresses a duplicate save. A client
    // retry of the same analysis lands inside this window and reuses the existing
    // row instead of creating a second one.
    private static readonly TimeSpan DedupeWindow = TimeSpan.FromMinutes(5);

    // save_sleep_recommendation tool: persist at most one recommendation for the
    // user per analysis. If an identical recommendation was saved for this user
    // within DedupeWindow, the existing row is returned instead of inserting a
    // duplicate — so retrying an analysis never creates a second row.
    public async Task<SleepRecommendationDto> SaveRecommendationAsync(
        long userId, SaveSleepRecommendationRequest req, string model, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);

        // Idempotency: if this user already saved a recommendation within the
        // dedupe window, reuse it. A retry of the same analysis lands here and
        // reuses the existing row, so it never creates a duplicate — even if the
        // model worded the recommendation slightly differently the second time.
        var existing = await conn.QuerySingleOrDefaultAsync<SleepRecommendation>(
            """
            SELECT id AS Id, user_id AS UserId, analysis_summary AS AnalysisSummary,
                   recommendation AS Recommendation, model AS Model,
                   tool_trace AS ToolTrace, created_at AS CreatedAt
            FROM sleep_recommendations
            WHERE user_id = @userId AND created_at >= @since
            ORDER BY id DESC LIMIT 1
            """,
            new { userId, since = DateTime.UtcNow - DedupeWindow });

        if (existing is not null)
            return new SleepRecommendationDto(
                existing.Id, existing.AnalysisSummary, existing.Recommendation,
                existing.Model, existing.CreatedAt);

        var id = await conn.ExecuteScalarAsync<long>(
            """
            INSERT INTO sleep_recommendations
                (user_id, analysis_summary, recommendation, model, tool_trace)
            VALUES (@userId, @summary, @recommendation, @model, @toolTrace);
            SELECT LAST_INSERT_ID();
            """,
            new
            {
                userId,
                summary = req.AnalysisSummary,
                recommendation = req.Recommendation,
                model,
                toolTrace = req.ToolTrace
            });

        var created = await conn.QuerySingleAsync<SleepRecommendation>(
            """
            SELECT id AS Id, user_id AS UserId, analysis_summary AS AnalysisSummary,
                   recommendation AS Recommendation, model AS Model,
                   tool_trace AS ToolTrace, created_at AS CreatedAt
            FROM sleep_recommendations WHERE id = @id
            """,
            new { id });

        return new SleepRecommendationDto(
            created.Id, created.AnalysisSummary, created.Recommendation,
            created.Model, created.CreatedAt);
    }
}
