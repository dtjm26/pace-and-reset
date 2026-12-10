using Microsoft.AspNetCore.Identity;
using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

// Thin wrapper around ASP.NET Core's PasswordHasher (PBKDF2). Keeps hashing in
// one place so controllers don't reference Identity directly.
public sealed class PasswordHashing
{
    private readonly PasswordHasher<User> _hasher = new();

    public string Hash(string password) => _hasher.HashPassword(new User(), password);

    public bool Verify(string hash, string password)
    {
        var result = _hasher.VerifyHashedPassword(new User(), hash, password);
        return result is PasswordVerificationResult.Success
            or PasswordVerificationResult.SuccessRehashNeeded;
    }
}
