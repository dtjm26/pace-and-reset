// Author: Chloe

using PaceAndReset.Api.Models;

namespace PaceAndReset.Api.Services;

public static class ActivityIntervalValidator
{
    public static (DateTime Start, DateTime End, int DurationMin)
        Validate(UpsertActivityRequest req)
    {
        if (req.StartAt is null || req.EndAt is null)
        {
            throw new ActivityValidationException(
                "Start and end times are required.");
        }

        DateTime start = req.StartAt.Value.UtcDateTime;
        DateTime end = req.EndAt.Value.UtcDateTime;

        if (end <= start)
        {
            throw new ActivityValidationException(
                "End time must be after start time.");
        }

        TimeSpan duration = end - start;

        if (duration.TotalMinutes < 1 ||
            duration.TotalMinutes >= 1440)
        {
            string message = req.Type == "sleep"
                ? "Sleep duration must be greater than 0 and less than 24 hours."
                : "Exercise duration must be greater than 0 and less than 24 hours.";

            throw new ActivityValidationException(message);
        }

        if (duration.Ticks % TimeSpan.TicksPerMinute != 0)
        {
            throw new ActivityValidationException(
                "Activity times must use whole-minute precision.");
        }

        return (start, end, (int)duration.TotalMinutes);
    }
}