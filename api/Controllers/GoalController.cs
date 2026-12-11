using Microsoft.AspNetCore.Mvc;
using PaceAndReset.Api.Models;
using PaceAndReset.Api.Services;

namespace PaceAndReset.Api.Controllers;

// The running goal for the signed-in user. Authenticated via [RequireSession]
// and scoped to CurrentUserId, so one user can never read or change another
// user's goal.
[ApiController]
[Route("goal")]
[RequireSession]
public sealed class GoalController : ControllerBase
{
    private readonly GoalService _goals;

    public GoalController(GoalService goals) => _goals = goals;

    private long CurrentUserId =>
        (long)HttpContext.Items[RequireSessionAttribute.UserIdItemKey]!;

    // GET /goal -> { goalType, raceDate? }
    [HttpGet]
    public async Task<IActionResult> Get(CancellationToken ct)
    {
        var goal = await _goals.GetForUserAsync(CurrentUserId, ct);
        return Ok(goal);
    }

    // PUT /goal { goalType, raceDate? } -> updated goal. raceDate null clears it.
    [HttpPut]
    public async Task<IActionResult> Update([FromBody] UpdateGoalRequest req, CancellationToken ct)
    {
        if (!ModelState.IsValid)
            return BadRequest(new { error = "goalType must be one of: general, 5k, 10k, half, full." });

        var goal = await _goals.UpdateForUserAsync(CurrentUserId, req, ct);
        return Ok(goal);
    }
}
