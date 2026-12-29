namespace PaceAndReset.Api.Models;

// Database row shapes. Property names map to column names via Dapper
// (snake_case columns are aliased in SQL, so these stay PascalCase).

public sealed class User
{
    public long Id { get; set; }
    public string Email { get; set; } = "";
    public string DisplayName { get; set; } = "";
    public string PasswordHash { get; set; } = "";
    public DateTime CreatedAt { get; set; }
}

public sealed class Session
{
    public long Id { get; set; }
    public string Token { get; set; } = "";
    public long UserId { get; set; }
    public DateTime CreatedAt { get; set; }
    public DateTime ExpiresAt { get; set; }
    public DateTime? RevokedAt { get; set; }
}

// One row per logged activity. type is "run" or "sleep". For runs DistanceKm is
// set; for sleep it is null. DurationMin is minutes for both.
public sealed class Activity
{
    public long Id { get; set; }
    public long UserId { get; set; }
    public string Type { get; set; } = "run";
    public DateTime ActivityDate { get; set; }
    public DateTime? StartAt { get; set; }
    public DateTime? EndAt { get; set; }
    public decimal? DistanceKm { get; set; }
    public int DurationMin { get; set; }
    public DateTime CreatedAt { get; set; }
}

// One row per successful Assistant exchange, owned by a user.
public sealed class ChatInteraction
{
    public long Id { get; set; }
    public long UserId { get; set; }
    public string Question { get; set; } = "";
    public string Reply { get; set; } = "";
    public string Model { get; set; } = "";
    public DateTime CreatedAt { get; set; }
}

// One row per saved general-wellness recommendation from the Analyse My Sleep
// agent, owned by a user. Written only when the agent's policy allows and at
// most once per analysis.
public sealed class SleepRecommendation
{
    public long Id { get; set; }
    public long UserId { get; set; }
    public string AnalysisSummary { get; set; } = "";
    public string Recommendation { get; set; } = "";
    public string Model { get; set; } = "";
    public string? ToolTrace { get; set; }
    public DateTime CreatedAt { get; set; }
}

// Author: Quek Xin Xian (With Claude)
// One row per food item a user logged. MealType is breakfast | lunch | dinner |
// snack. Calories are required; macros (grams) are optional and null when unknown.
public sealed class FoodLog
{
    public long Id { get; set; }
    public long UserId { get; set; }
    public DateTime LogDate { get; set; }
    public string MealType { get; set; } = "";
    public string FoodName { get; set; } = "";
    public string? Serving { get; set; }
    public int Calories { get; set; }
    public decimal? ProteinG { get; set; }
    public decimal? CarbsG { get; set; }
    public decimal? FatG { get; set; }
    public DateTime CreatedAt { get; set; }
}
