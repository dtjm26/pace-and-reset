using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.Mvc.Filters;

namespace PaceAndReset.Api.Services;

// Marks a controller/action as requiring a valid session token. The filter reads
// the "Authorization: Bearer <token>" header, resolves it to a user id via
// AuthService, and stores the id in HttpContext.Items["UserId"]. Missing or
// invalid tokens get a 401 before the action runs.
public sealed class RequireSessionAttribute : Attribute, IAsyncAuthorizationFilter
{
    public const string UserIdItemKey = "UserId";
    public const string TokenItemKey = "SessionToken";

    public async Task OnAuthorizationAsync(AuthorizationFilterContext context)
    {
        var header = context.HttpContext.Request.Headers.Authorization.ToString();
        const string prefix = "Bearer ";

        if (string.IsNullOrEmpty(header) || !header.StartsWith(prefix, StringComparison.OrdinalIgnoreCase))
        {
            context.Result = new UnauthorizedObjectResult(new { error = "Missing bearer token." });
            return;
        }

        var token = header[prefix.Length..].Trim();
        var auth = context.HttpContext.RequestServices.GetRequiredService<AuthService>();
        var userId = await auth.ResolveUserIdAsync(token, context.HttpContext.RequestAborted);

        if (userId is null)
        {
            context.Result = new UnauthorizedObjectResult(new { error = "Invalid or expired session." });
            return;
        }

        context.HttpContext.Items[UserIdItemKey] = userId.Value;
        context.HttpContext.Items[TokenItemKey] = token;
    }
}
