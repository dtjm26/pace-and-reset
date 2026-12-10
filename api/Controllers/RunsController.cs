using Microsoft.AspNetCore.Mvc;
using PaceAndReset.Api.Models;
using PaceAndReset.Api.Services;

namespace PaceAndReset.Api.Controllers;

[ApiController]
[Route("runs")]
[RequireSession] // every action here needs a valid session token
public sealed class RunsController : ControllerBase
{
    private readonly RunService _runs;

    public RunsController(RunService runs) => _runs = runs;

    private long CurrentUserId =>
        (long)HttpContext.Items[RequireSessionAttribute.UserIdItemKey]!;

    // GET /runs -> the signed-in user's runs, newest first.
    [HttpGet]
    public async Task<IActionResult> List(CancellationToken ct)
    {
        var runs = await _runs.ListForUserAsync(CurrentUserId, ct);
        return Ok(runs);
    }

    // POST /runs { date, distanceKm, durationMin } -> created run.
    [HttpPost]
    public async Task<IActionResult> Create([FromBody] CreateRunRequest req, CancellationToken ct)
    {
        var created = await _runs.CreateAsync(CurrentUserId, req, ct);
        return CreatedAtAction(nameof(List), new { id = created.Id }, created);
    }
}
