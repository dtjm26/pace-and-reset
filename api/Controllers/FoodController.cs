using Microsoft.AspNetCore.Mvc;
using PaceAndReset.Api.Models;
using PaceAndReset.Api.Services;

namespace PaceAndReset.Api.Controllers;

// Author: Quek Xin Xian
// Food log: users record what they ate (calories + optional macros) and see daily
// totals. Every action is scoped to the signed-in user via [RequireSession] +
// CurrentUserId, so another user's entry looks like it does not exist (404).
[ApiController]
[Route("food")]
[RequireSession]
public sealed class FoodController : ControllerBase
{
    private readonly FoodLogService _food;

    // Author: Quek Xin Xian
    public FoodController(FoodLogService food) => _food = food;

    private long CurrentUserId =>
        (long)HttpContext.Items[RequireSessionAttribute.UserIdItemKey]!;

    // Author: Quek Xin Xian
    // GET /food?date=YYYY-MM-DD           one day
    // GET /food?from=YYYY-MM-DD&to=...    inclusive range (either bound optional)
    // GET /food                           all entries
    [HttpGet]
    public async Task<IActionResult> List(
        [FromQuery] DateOnly? date, [FromQuery] DateOnly? from, [FromQuery] DateOnly? to,
        CancellationToken ct)
    {
        if (date is not null && (from is not null || to is not null))
            return BadRequest(new { error = "Use either date, or from/to, not both." });
        if (from is not null && to is not null && from > to)
            return BadRequest(new { error = "from must be on or before to." });

        if (date is not null) { from = date; to = date; }

        var items = await _food.ListForUserAsync(CurrentUserId, from, to, ct);
        return Ok(items);
    }

    // Author: Quek Xin Xian
    // GET /food/summary?date=YYYY-MM-DD
    [HttpGet("summary")]
    public async Task<IActionResult> Summary([FromQuery] DateOnly? date, CancellationToken ct)
    {
        if (date is null)
            return BadRequest(new { error = "date is required (YYYY-MM-DD)." });

        var summary = await _food.GetDaySummaryAsync(CurrentUserId, date.Value, ct);
        return Ok(summary);
    }

    // Author: Quek Xin Xian
    // GET /food/{id}
    [HttpGet("{id:long}")]
    public async Task<IActionResult> Get(long id, CancellationToken ct)
    {
        var item = await _food.GetForUserAsync(CurrentUserId, id, ct);
        return item is null ? NotFound() : Ok(item);
    }

    // Author: Quek Xin Xian
    // POST /food  { date, mealType, foodName, serving?, calories, proteinG?, carbsG?, fatG? }
    [HttpPost]
    public async Task<IActionResult> Create([FromBody] UpsertFoodLogRequest req, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(req.FoodName))
            return BadRequest(new { error = "foodName is required." });

        var created = await _food.CreateAsync(CurrentUserId, req, ct);
        return CreatedAtAction(nameof(Get), new { id = created.Id }, created);
    }

    // Author: Quek Xin Xian
    // PUT /food/{id}  (full update)
    [HttpPut("{id:long}")]
    public async Task<IActionResult> Update(long id, [FromBody] UpsertFoodLogRequest req, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(req.FoodName))
            return BadRequest(new { error = "foodName is required." });

        var updated = await _food.UpdateAsync(CurrentUserId, id, req, ct);
        return updated is null ? NotFound() : Ok(updated);
    }

    // Author: Quek Xin Xian
    // DELETE /food/{id}
    [HttpDelete("{id:long}")]
    public async Task<IActionResult> Delete(long id, CancellationToken ct)
    {
        var deleted = await _food.DeleteAsync(CurrentUserId, id, ct);
        return deleted ? NoContent() : NotFound();
    }
}
