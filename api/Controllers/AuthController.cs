using Microsoft.AspNetCore.Mvc;
using PaceAndReset.Api.Models;
using PaceAndReset.Api.Services;

namespace PaceAndReset.Api.Controllers;

[ApiController]
[Route("auth")]
public sealed class AuthController : ControllerBase
{
    private readonly AuthService _auth;

    public AuthController(AuthService auth) => _auth = auth;

    // POST /auth/login  { email, password } -> { token, expiresAt, user }
    [HttpPost("login")]
    public async Task<IActionResult> Login([FromBody] LoginRequest req, CancellationToken ct)
    {
        var result = await _auth.LoginAsync(req.Email, req.Password, ct);
        if (result is null)
            return Unauthorized(new { error = "Invalid email or password." });

        return Ok(result);
    }

    // POST /auth/logout  (bearer) -> 204; revokes the current session.
    [HttpPost("logout")]
    [RequireSession]
    public async Task<IActionResult> Logout(CancellationToken ct)
    {
        var token = (string)HttpContext.Items[RequireSessionAttribute.TokenItemKey]!;
        await _auth.LogoutAsync(token, ct);
        return NoContent();
    }
}
