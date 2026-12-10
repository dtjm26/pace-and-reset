using Microsoft.AspNetCore.Mvc;

namespace PaceAndReset.Api.Controllers;

[ApiController]
[Route("health")]
public sealed class HealthController : ControllerBase
{
    // Liveness check. No auth, no database. Lets the app/dev confirm the API is up.
    [HttpGet]
    public IActionResult Get() => Ok(new { status = "ok", service = "pace-and-reset-api" });
}
