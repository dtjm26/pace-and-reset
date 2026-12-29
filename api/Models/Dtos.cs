using System.ComponentModel.DataAnnotations;

namespace PaceAndReset.Api.Models;

// Request/response shapes exchanged with the Android app as JSON.
// Validation attributes sit directly on the record constructor parameters;
// ASP.NET Core ignores (and rejects) attributes targeted at the generated
// property for positional records.

public sealed record LoginRequest(
    [Required, EmailAddress] string Email,
    [Required] string Password);

public sealed record UserDto(long Id, string Email, string DisplayName);

public sealed record LoginResponse(string Token, DateTime ExpiresAt, UserDto User);

// ---- Activities (Milestone 2) ----
// A single resource covers both runs and sleep. type is "run" or "sleep".
// Runs carry distanceKm; sleep omits it (null). durationMin is minutes for both.

public sealed record UpsertActivityRequest(
    [Required, RegularExpression("^(run|sleep)$", ErrorMessage = "type must be 'run' or 'sleep'.")]
    string Type,
    // Optional: required/positive for runs, must be absent for sleep.
    // Enforced in the controller so the message is specific to each type.
    [Range(0.01, 1000)] decimal? DistanceKm,
    [Required] DateTimeOffset? StartAt,
    [Required] DateTimeOffset? EndAt);

/*public sealed record UpsertActivityRequest(
    [Required, RegularExpression("^(run|sleep)$", ErrorMessage = "type must be 'run' or 'sleep'.")]
    string Type,
    [Required] DateOnly Date,
    // Optional: required/positive for runs, must be absent for sleep. Enforced in
    // the controller so the message is specific to each type.
    [Range(0.01, 1000)] decimal? DistanceKm,
    [Range(1, 1439, ErrorMessage = "Activity duration must be greater than 0 and less than 24 hours.")] int DurationMin);*/

public sealed record ActivityDto(
    long Id,
    string Type,
    DateOnly Date,
    decimal? DistanceKm,
    int DurationMin,
    DateTimeOffset? StartAt,
    DateTimeOffset? EndAt,
    DateTime CreatedAt);

// ---- Chat / Assistant (Milestone 3) ----
// The user's question is sent to a local Ollama model. The user's stored
// wellness records are NOT attached automatically.

public sealed record ChatRequest(
    [Required(ErrorMessage = "A question is required.")]
    [StringLength(2000, MinimumLength = 1, ErrorMessage = "A question must be 1 to 2000 characters.")]
    string Question);

public sealed record ChatResponse(string Reply, string Model);

// ---- Goal (Milestone 4) ----
// One running goal per user, with an optional race date. goalType is one of
// general | 5k | 10k | half | full. Changing the goal never touches the user's
// activity records.

public sealed record GoalDto(string GoalType, DateOnly? RaceDate);

public sealed record UpdateGoalRequest(
    [Required, RegularExpression("^(general|5k|10k|half|full)$",
        ErrorMessage = "goalType must be one of: general, 5k, 10k, half, full.")]
    string GoalType,
    // Optional. Null clears the race date.
    DateOnly? RaceDate);

// ---- Analyse My Sleep (Milestone 6) ----
// The three shapes below back the agent's three tools. Every one is scoped to
// the signed-in user on the server; the model never supplies a user id.

// get_sleep_goal tool result: the user's chosen nightly target + running goal.
public sealed record SleepGoalDto(int TargetMinutes, string GoalType);

// A single sleep record returned to the agent (get_sleep_records tool).
public sealed record SleepRecordDto(DateOnly Date, int DurationMin);

// get_sleep_records tool result: records inside the requested window plus the
// counts the agent needs to reason about how much data it has.
public sealed record SleepRecordsDto(
    IReadOnlyList<SleepRecordDto> Records,
    int ReturnedCount,
    int TotalCount,
    bool Truncated);

// save_sleep_recommendation tool argument. The agent supplies only wellness
// text; the user id comes from the authenticated session, never the model.
public sealed record SaveSleepRecommendationRequest(
    [Required, StringLength(2000, MinimumLength = 1)] string AnalysisSummary,
    [Required, StringLength(2000, MinimumLength = 1)] string Recommendation,
    [StringLength(100)] string? Model,
    string? ToolTrace);

public sealed record SleepRecommendationDto(
    long Id, string AnalysisSummary, string Recommendation, string Model, DateTime CreatedAt);

// PUT /sleep/target — set the user's chosen nightly target (demo target, not
// medical). Bounded to a sensible 1–24 hour range.
public sealed record UpdateSleepTargetRequest(
    [Range(60, 1440, ErrorMessage = "targetMinutes must be between 60 and 1440.")]
    int TargetMinutes);

// POST /sleep/analyse result returned to the Android app. recommendation is null
// when the agent chose not to save one (target met, too little data, etc.).
public sealed record SleepAnalysisResultDto(
    string Status,            // "saved" | "no_action" | "insufficient_data" | "unavailable"
    string Summary,
    string? Recommendation,
    bool Saved,
    IReadOnlyList<ToolCallTraceDto> ToolCalls,
    string Model);

// One entry in the demo tool-call trace: which tool the model chose, the
// arguments it passed, and a short note about the result.
public sealed record ToolCallTraceDto(string Tool, string Arguments, string Result);

// ---- Food log ----
// Author: Quek Xin Xian (With Claude)
// The user types each food's calories (and optionally macros) when logging it.
// mealType is one of breakfast | lunch | dinner | snack.

// POST /food and PUT /food/{id} body.
public sealed record UpsertFoodLogRequest(
    [Required] DateOnly Date,
    [Required, RegularExpression("^(breakfast|lunch|dinner|snack)$",
        ErrorMessage = "mealType must be one of: breakfast, lunch, dinner, snack.")]
    string MealType,
    [Required, StringLength(200, MinimumLength = 1)] string FoodName,
    [StringLength(100)] string? Serving,
    [Range(0, 10000)] int Calories,
    [Range(0, 1000)] decimal? ProteinG,
    [Range(0, 1000)] decimal? CarbsG,
    [Range(0, 1000)] decimal? FatG);


// A single food entry returned to the app.
public sealed record FoodLogDto(
    long Id,
    DateOnly Date,
    string MealType,
    string FoodName,
    string? Serving,
    int Calories,
    decimal? ProteinG,
    decimal? CarbsG,
    decimal? FatG,
    DateTime CreatedAt);


// Totals for one meal on one day. Missing macros count as 0.
public sealed record MealTotalsDto(
    string MealType,
    int Calories,
    decimal ProteinG,
    decimal CarbsG,
    decimal FatG,
    int EntryCount);


// GET /food/summary?date= result: the day's totals plus a breakdown per meal
// (only meals that have entries, in breakfast, lunch, dinner, snack order).
public sealed record FoodDaySummaryDto(
    DateOnly Date,
    int TotalCalories,
    decimal TotalProteinG,
    decimal TotalCarbsG,
    decimal TotalFatG,
    IReadOnlyList<MealTotalsDto> Meals);
