// Author: Chloe

namespace PaceAndReset.Api.Services;

public sealed class ActivityValidationException : Exception
{
    public ActivityValidationException(string message)
        : base(message) { }
}