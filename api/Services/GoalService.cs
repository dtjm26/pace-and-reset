using Dapper;
using PaceAndReset.Api.Data;
using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

// Reads and writes the per-user running goal. The goal lives on the users row,
// so updating it only changes goal_type / race_date and never touches the
// user's activities. Everything is scoped by user id.
public sealed class GoalService
{
    private readonly Db _db;

    public GoalService(Db db) => _db = db;

    public async Task<GoalDto> GetForUserAsync(long userId, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var row = await conn.QuerySingleAsync<(string GoalType, DateTime? RaceDate)>(
            "SELECT goal_type AS GoalType, race_date AS RaceDate FROM users WHERE id = @userId",
            new { userId });

        return new GoalDto(
            row.GoalType,
            row.RaceDate is null ? null : DateOnly.FromDateTime(row.RaceDate.Value));
    }

    public async Task<GoalDto> UpdateForUserAsync(long userId, UpdateGoalRequest req, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var raceDate = req.RaceDate?.ToDateTime(TimeOnly.MinValue);

        await conn.ExecuteAsync(
            "UPDATE users SET goal_type = @goalType, race_date = @raceDate WHERE id = @userId",
            new { userId, goalType = req.GoalType, raceDate });

        return await GetForUserAsync(userId, ct);
    }
}
