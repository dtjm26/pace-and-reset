using Dapper;
using PaceAndReset.Api.Data;
using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

// Author: Quek Xin Xian
// CRUD and daily totals for food log entries. Every query is scoped to a user id
// so one user can never read, update, or delete another user's entries. Update
// and delete report whether a row was affected, which the controller turns into
// 404 for a wrong owner.
public sealed class FoodLogService
{
    private readonly Db _db;

    // Author: Quek Xin Xian
    public FoodLogService(Db db) => _db = db;

    // Order meals appear in the daily summary.
    private static readonly string[] MealOrder = ["breakfast", "lunch", "dinner", "snack"];

    private const string SelectColumns =
        """
        SELECT id AS Id, user_id AS UserId, log_date AS LogDate, meal_type AS MealType,
               food_name AS FoodName, serving AS Serving, calories AS Calories,
               protein_g AS ProteinG, carbs_g AS CarbsG, fat_g AS FatG, created_at AS CreatedAt
        FROM food_logs
        """;

    // Author: Quek Xin Xian
    // Entries between from and to (inclusive). Either bound may be null (open).
    // Newest day first; within a day, in meal order then newest first.
    public async Task<IReadOnlyList<FoodLogDto>> ListForUserAsync(
        long userId, DateOnly? from, DateOnly? to, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var rows = await conn.QueryAsync<FoodLog>(
            $"""
            {SelectColumns}
            WHERE user_id = @userId
              AND (@from IS NULL OR log_date >= @from)
              AND (@to IS NULL OR log_date <= @to)
            ORDER BY log_date DESC,
                     FIELD(meal_type, 'breakfast', 'lunch', 'dinner', 'snack'),
                     id DESC
            """,
            new
            {
                userId,
                from = from?.ToDateTime(TimeOnly.MinValue),
                to = to?.ToDateTime(TimeOnly.MinValue),
            });

        return rows.Select(ToDto).ToList();
    }

    // Author: Quek Xin Xian
    public async Task<FoodLogDto?> GetForUserAsync(long userId, long id, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var row = await conn.QuerySingleOrDefaultAsync<FoodLog>(
            $"{SelectColumns} WHERE id = @id AND user_id = @userId",
            new { id, userId });

        return row is null ? null : ToDto(row);
    }

    // Author: Quek Xin Xian
    public async Task<FoodLogDto> CreateAsync(long userId, UpsertFoodLogRequest req, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var id = await conn.ExecuteScalarAsync<long>(
            """
            INSERT INTO food_logs
              (user_id, log_date, meal_type, food_name, serving, calories, protein_g, carbs_g, fat_g)
            VALUES
              (@userId, @date, @MealType, @foodName, @serving, @Calories, @ProteinG, @CarbsG, @FatG);
            SELECT LAST_INSERT_ID();
            """,
            Params(userId, req));

        var created = await conn.QuerySingleAsync<FoodLog>(
            $"{SelectColumns} WHERE id = @id",
            new { id });

        return ToDto(created);
    }

    // Author: Quek Xin Xian
    // Returns the updated entry, or null if no entry with that id belongs to the user.
    public async Task<FoodLogDto?> UpdateAsync(long userId, long id, UpsertFoodLogRequest req, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var p = new DynamicParameters(Params(userId, req));
        p.Add("id", id);

        var affected = await conn.ExecuteAsync(
            """
            UPDATE food_logs
            SET log_date = @date, meal_type = @MealType, food_name = @foodName, serving = @serving,
                calories = @Calories, protein_g = @ProteinG, carbs_g = @CarbsG, fat_g = @FatG
            WHERE id = @id AND user_id = @userId
            """,
            p);

        // MySQL reports 0 affected rows when nothing changed, so confirm ownership
        // by reading the row back rather than trusting the count alone.
        if (affected == 0)
            return await GetForUserAsync(userId, id, ct);

        var updated = await conn.QuerySingleAsync<FoodLog>(
            $"{SelectColumns} WHERE id = @id",
            new { id });

        return ToDto(updated);
    }

    // Author: Quek Xin Xian
    // Returns true if an entry owned by the user was deleted.
    public async Task<bool> DeleteAsync(long userId, long id, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var affected = await conn.ExecuteAsync(
            "DELETE FROM food_logs WHERE id = @id AND user_id = @userId",
            new { id, userId });

        return affected > 0;
    }

    // Author: Quek Xin Xian
    // Totals for one day, overall and per meal. A day with no entries returns
    // zeros and an empty meal list. Missing macros count as 0.
    public async Task<FoodDaySummaryDto> GetDaySummaryAsync(long userId, DateOnly date, CancellationToken ct)
    {
        using var conn = await _db.OpenAsync(ct);
        var rows = await conn.QueryAsync<MealTotalsRow>(
            """
            SELECT meal_type                     AS MealType,
                   CAST(SUM(calories) AS SIGNED) AS Calories,
                   COALESCE(SUM(protein_g), 0)   AS ProteinG,
                   COALESCE(SUM(carbs_g), 0)     AS CarbsG,
                   COALESCE(SUM(fat_g), 0)       AS FatG,
                   CAST(COUNT(*) AS SIGNED)      AS EntryCount
            FROM food_logs
            WHERE user_id = @userId AND log_date = @date
            GROUP BY meal_type
            """,
            new { userId, date = date.ToDateTime(TimeOnly.MinValue) });

        var meals = rows
            .OrderBy(m => Array.IndexOf(MealOrder, m.MealType))
            .Select(m => new MealTotalsDto(
                m.MealType, (int)m.Calories, m.ProteinG, m.CarbsG, m.FatG, (int)m.EntryCount))
            .ToList();

        return new FoodDaySummaryDto(
            date,
            meals.Sum(m => m.Calories),
            meals.Sum(m => m.ProteinG),
            meals.Sum(m => m.CarbsG),
            meals.Sum(m => m.FatG),
            meals);
    }

    // Author: Quek Xin Xian
    // Raw per-meal row from the summary query. MySQL returns SUM/COUNT as 64-bit
    // values, so this is mapped first and converted to MealTotalsDto afterwards.
    private sealed class MealTotalsRow
    {
        public string MealType { get; set; } = "";
        public long Calories { get; set; }
        public decimal ProteinG { get; set; }
        public decimal CarbsG { get; set; }
        public decimal FatG { get; set; }
        public long EntryCount { get; set; }
    }

    // Author: Quek Xin Xian
    // Shared insert/update parameters; trims text and stores a blank serving as null.
    private static object Params(long userId, UpsertFoodLogRequest req) => new
    {
        userId,
        date = req.Date.ToDateTime(TimeOnly.MinValue),
        req.MealType,
        foodName = req.FoodName.Trim(),
        serving = string.IsNullOrWhiteSpace(req.Serving) ? null : req.Serving.Trim(),
        req.Calories,
        req.ProteinG,
        req.CarbsG,
        req.FatG,
    };

    // Author: Quek Xin Xian
    private static FoodLogDto ToDto(FoodLog f) => new(
        f.Id,
        DateOnly.FromDateTime(f.LogDate),
        f.MealType,
        f.FoodName,
        f.Serving,
        f.Calories,
        f.ProteinG,
        f.CarbsG,
        f.FatG,
        f.CreatedAt);
}
