using Microsoft.AspNetCore.Mvc;
using PaceAndReset.Api.Models;
using PaceAndReset.Api.Services;

namespace PaceAndReset.Api.Controllers;

// The Assistant endpoint. Authenticated like the other resources via
// [RequireSession]. The controller stays small: it validates input and the
// session, then hands the question to ChatService (which calls Ollama and saves
// the exchange). A model failure becomes a 503 with a retryable message.
[ApiController]
[Route("chat")]
[RequireSession]
public sealed class ChatController : ControllerBase
{
    private readonly ChatService _chat;

    public ChatController(ChatService chat) => _chat = chat;

    private long CurrentUserId =>
        (long)HttpContext.Items[RequireSessionAttribute.UserIdItemKey]!;

    // POST /chat  { question } -> { reply, model }
    [HttpPost]
    public async Task<IActionResult> Ask([FromBody] ChatRequest req, CancellationToken ct)
    {
        // ModelState covers the [Required]/[StringLength] on ChatRequest.Question.
        if (!ModelState.IsValid)
            return BadRequest(new { error = "A question is required (1 to 2000 characters)." });

        try
        {
            var result = await _chat.AskAsync(CurrentUserId, req.Question.Trim(), ct);
            return Ok(result);
        }
        catch (ChatUnavailableException ex)
        {
            // 503 signals the app to show a retry message; the request can be retried.
            return StatusCode(StatusCodes.Status503ServiceUnavailable,
                new { error = ex.Message, retryable = true });
        }
    }
}
