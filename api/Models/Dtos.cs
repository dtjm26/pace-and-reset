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
    [Required] DateOnly Date,
    // Optional: required/positive for runs, must be absent for sleep. Enforced in
    // the controller so the message is specific to each type.
    [Range(0.01, 1000)] decimal? DistanceKm,
    [Range(1, 100000)] int DurationMin);

public sealed record ActivityDto(
    long Id,
    string Type,
    DateOnly Date,
    decimal? DistanceKm,
    int DurationMin,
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
