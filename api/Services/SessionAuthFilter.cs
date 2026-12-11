using System.IdentityModel.Tokens.Jwt;
using System.Security.Claims;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.Mvc.Filters;

namespace PaceAndReset.Api.Services;

// Protects a controller/action. The JwtBearer middleware has already validated
// the token's signature, issuer, audience, and expiry before this filter runs
// (an invalid/missing/expired/modified token never reaches here -> 401). This
// filter adds the revocation check: it reads the "sid" claim (the server-side
// session id) and confirms that session is still active, so a logged-out JWT is
// rejected immediately. The resolved user id is stored in HttpContext.Items so
// the existing controllers keep working unchanged.
public sealed class RequireSessionAttribute : Attribute, IAsyncAuthorizationFilter
{
    public const string UserIdItemKey = "UserId";
    public const string SessionIdItemKey = "SessionId";

    public async Task OnAuthorizationAsync(AuthorizationFilterContext context)
    {
        var user = context.HttpContext.User;

        // Signature/issuer/audience/expiry are enforced by the JwtBearer middleware.
        if (user?.Identity is null || !user.Identity.IsAuthenticated)
        {
            context.Result = new UnauthorizedObjectResult(new { error = "Missing or invalid token." });
            return;
        }

        var sessionId = user.FindFirstValue(AuthService.SessionIdClaim);
        var subValue = user.FindFirstValue(ClaimTypes.NameIdentifier)
                       ?? user.FindFirstValue(JwtRegisteredClaimNames.Sub);

        if (string.IsNullOrEmpty(sessionId) || !long.TryParse(subValue, out var subUserId))
        {
            context.Result = new UnauthorizedObjectResult(new { error = "Token is missing required claims." });
            return;
        }

        var auth = context.HttpContext.RequestServices.GetRequiredService<AuthService>();
        var activeUserId = await auth.ResolveActiveSessionUserAsync(sessionId, context.HttpContext.RequestAborted);

        // Session must still be active AND belong to the same user the token claims.
        if (activeUserId is null || activeUserId.Value != subUserId)
        {
            context.Result = new UnauthorizedObjectResult(new { error = "Session is no longer valid." });
            return;
        }

        context.HttpContext.Items[UserIdItemKey] = subUserId;
        context.HttpContext.Items[SessionIdItemKey] = sessionId;
    }
}
