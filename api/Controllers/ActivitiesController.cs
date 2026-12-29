using Microsoft.AspNetCore.Mvc;
using PaceAndReset.Api.Models;
using PaceAndReset.Api.Services;

namespace PaceAndReset.Api.Controllers;

// CRUD for runs and sleep, as a single resource. Every action is scoped to the
// signed-in user via [RequireSession] + CurrentUserId, so cross-user reads,
// updates, and deletes are impossible: a record owned by another user looks like
// it does not exist (404).
[ApiController]
[Route("activities")]
[RequireSession]
public sealed class ActivitiesController : ControllerBase
{
    private readonly ActivityService _activities;

    public ActivitiesController(ActivityService activities) => _activities = activities;

    private long CurrentUserId =>
        (long)HttpContext.Items[RequireSessionAttribute.UserIdItemKey]!;

    // GET /activities?type=run|sleep  (type omitted => all), newest first.
    [HttpGet]
    public async Task<IActionResult> List([FromQuery] string? type, CancellationToken ct)
    {
        if (type is not null && type is not ("run" or "sleep"))
            return BadRequest(new { error = "type must be 'run' or 'sleep' when provided." });

        var items = await _activities.ListForUserAsync(CurrentUserId, type, ct);
        return Ok(items);
    }

    // GET /activities/{id}
    [HttpGet("{id:long}")]
    public async Task<IActionResult> Get(long id, CancellationToken ct)
    {
        var item = await _activities.GetForUserAsync(CurrentUserId, id, ct);
        return item is null ? NotFound() : Ok(item);
    }

    // POST /activities  { type, date, distanceKm?, durationMin }
    [HttpPost]
    public async Task<IActionResult> Create([FromBody] UpsertActivityRequest req, CancellationToken ct)
    {
        if (!TypeShapeValid(req, out var error)) return BadRequest(new { error });

        try
        {
            var created = await _activities.CreateAsync(CurrentUserId, req, ct);
            return CreatedAtAction(nameof(Get), new { id = created.Id }, created);
        }
        catch (ActivityValidationException ex)
        {
            return BadRequest(new { error = ex.Message });

        }
    }

    // PUT /activities/{id}  (full update)
    [HttpPut("{id:long}")]
    public async Task<IActionResult> Update(long id, [FromBody] UpsertActivityRequest req, CancellationToken ct)
    {
        if (!TypeShapeValid(req, out var error)) return BadRequest(new { error });

        try
        {
            var updated = await _activities.UpdateAsync(CurrentUserId, id, req, ct);
            return updated is null ? NotFound() : Ok(updated);
        }
        catch (ActivityValidationException ex)
        {
            return BadRequest(new { error = ex.Message });

        }
    }

    // DELETE /activities/{id}
    [HttpDelete("{id:long}")]
    public async Task<IActionResult> Delete(long id, CancellationToken ct)
    {
        var deleted = await _activities.DeleteAsync(CurrentUserId, id, ct);
        return deleted ? NoContent() : NotFound();
    }

    // A run needs a positive distance; sleep must not carry one.
    private static bool TypeShapeValid(UpsertActivityRequest req, out string error)
    {
        error = "";
        if (req.Type == "run" && req.DistanceKm is null or <= 0)
        {
            error = "distanceKm is required and must be positive for a run.";
            return false;
        }
        if (req.Type == "sleep" && req.DistanceKm is not null)
        {
            error = "distanceKm must be omitted for a sleep record.";
            return false;
        }
        return true;
    }
}
