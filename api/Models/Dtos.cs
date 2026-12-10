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

public sealed record CreateRunRequest(
    // ISO date, e.g. "2025-12-09"
    [Required] DateOnly Date,
    [Range(0.01, 1000)] decimal DistanceKm,
    [Range(1, 100000)] int DurationMin);

public sealed record RunDto(
    long Id,
    DateOnly Date,
    decimal DistanceKm,
    int DurationMin,
    DateTime CreatedAt);
