using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.Extensions.Options;
using Microsoft.IdentityModel.Tokens;
using PaceAndReset.Api.Data;
using PaceAndReset.Api.Services;

var builder = WebApplication.CreateBuilder(args);

// JSON: camelCase out, and render DateOnly as "yyyy-MM-dd" by default (System.Text.Json
// already serializes DateOnly as an ISO date string in .NET 10).
builder.Services.AddControllers().AddJsonOptions(o =>
{
    o.JsonSerializerOptions.PropertyNamingPolicy = JsonNamingPolicy.CamelCase;
    o.JsonSerializerOptions.DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull;
});

builder.Services.AddOpenApi();

// App services
builder.Services.AddSingleton<Db>();
builder.Services.AddSingleton<PasswordHashing>();
builder.Services.AddScoped<AuthService>();
builder.Services.AddScoped<ActivityService>();
builder.Services.AddScoped<GoalService>();
builder.Services.AddScoped<SleepService>();
builder.Services.AddScoped<FoodLogService>();
builder.Services.AddScoped<DemoSeeder>();

// JWT config (issuer, audience, signing key, expiry). The signing key must come
// from user-secrets or an environment variable (Jwt__SigningKey); never commit it.
builder.Services.Configure<JwtOptions>(builder.Configuration.GetSection(JwtOptions.SectionName));
var jwtOptions = builder.Configuration.GetSection(JwtOptions.SectionName).Get<JwtOptions>() ?? new JwtOptions();
if (string.IsNullOrWhiteSpace(jwtOptions.SigningKey))
    throw new InvalidOperationException(
        "Missing Jwt:SigningKey. Set it via user-secrets or the Jwt__SigningKey environment variable. See api/README.md.");

// Validate the token's signature, issuer, audience, and expiry on every request.
builder.Services.AddAuthentication(JwtBearerDefaults.AuthenticationScheme)
    .AddJwtBearer(options =>
    {
        options.TokenValidationParameters = new TokenValidationParameters
        {
            ValidateIssuerSigningKey = true,
            IssuerSigningKey = new SymmetricSecurityKey(Encoding.UTF8.GetBytes(jwtOptions.SigningKey)),
            ValidateIssuer = true,
            ValidIssuer = jwtOptions.Issuer,
            ValidateAudience = true,
            ValidAudience = jwtOptions.Audience,
            ValidateLifetime = true,
            ClockSkew = TimeSpan.FromSeconds(30)
        };
    });
builder.Services.AddAuthorization();

// Ollama config (base URL, model, timeout) is backend-configurable.
builder.Services.Configure<OllamaOptions>(
    builder.Configuration.GetSection(OllamaOptions.SectionName));

// ChatService talks to Ollama over a typed HttpClient whose base address and
// timeout come from the bound OllamaOptions.
builder.Services.AddHttpClient<ChatService>((sp, http) =>
{
    var opts = sp.GetRequiredService<IOptions<OllamaOptions>>().Value;
    http.BaseAddress = new Uri(opts.BaseUrl);
    http.Timeout = TimeSpan.FromSeconds(opts.TimeoutSeconds);
});

// SleepAgent config (local Python/FastAPI agent) is backend-configurable.
builder.Services.Configure<SleepAgentOptions>(
    builder.Configuration.GetSection(SleepAgentOptions.SectionName));

// SleepAgentService talks to the local Python agent over a typed HttpClient
// whose base address and timeout come from SleepAgentOptions.
builder.Services.AddHttpClient<SleepAgentService>((sp, http) =>
{
    var opts = sp.GetRequiredService<IOptions<SleepAgentOptions>>().Value;
    http.BaseAddress = new Uri(opts.BaseUrl);
    http.Timeout = TimeSpan.FromSeconds(opts.TimeoutSeconds);
});

// ---------------------------------------------------------
// RAG RETRIEVAL SERVICE REGISTRATION
// Author: Nurulhafizah Haron
//
// Connects the .NET chatbot to the FastAPI RAG endpoint.
// ---------------------------------------------------------
builder.Services.AddHttpClient<RagRetrievalService>(http =>
{
    http.BaseAddress = new Uri(
        builder.Configuration["Rag:BaseUrl"]
        ?? "http://sleep-agent:8099"
    );

    http.Timeout = TimeSpan.FromSeconds(30);
});

// OllamaChatProvider talks to the local Ollama server over a typed
// HttpClient whose base address and timeout come from OllamaOptions.
// ChatService uses IChatProvider so other AI providers can be added later.
builder.Services.AddHttpClient<OllamaChatProvider>((sp, http) =>
{
    var opts = sp.GetRequiredService<IOptions<OllamaOptions>>().Value;

    http.BaseAddress = new Uri(opts.BaseUrl);
    http.Timeout = TimeSpan.FromSeconds(opts.TimeoutSeconds);
});

// Register Ollama as the active chat provider for now.
// Later, configuration will select Ollama or OpenRouter.
// AddTransient:	A new instance is resolved each time it is requested
builder.Services.AddTransient<IChatProvider>(sp =>
    sp.GetRequiredService<OllamaChatProvider>());

// ChatService coordinates generation and database persistence.
// It no longer owns a provider-specific HttpClient.
// AddScoped: One instance per HTTP request scope
builder.Services.AddScoped<ChatService>();


var app = builder.Build();

if (app.Environment.IsDevelopment())
{
    app.MapOpenApi();
}

// No HTTPS redirect: the Android emulator talks to the API over plain HTTP at
// http://10.0.2.2:<port>. HTTPS would require a trusted cert on the emulator.
app.UseAuthentication();
app.UseAuthorization();
app.MapControllers();

// Seed the demo account on startup. If the database is unreachable (no TCP, bad
// credentials), log a clear warning and keep running so /health still works.
using (var scope = app.Services.CreateScope())
{
    var log = scope.ServiceProvider.GetRequiredService<ILogger<Program>>();
    try
    {
        await scope.ServiceProvider.GetRequiredService<DemoSeeder>().SeedAsync();
    }
    catch (Exception ex)
    {
        log.LogWarning(ex,
            "Demo seeding skipped: database not reachable. Check ConnectionStrings:MySql, " +
            "that the schema exists, and that MySQL listens on TCP 3306.");
    }
}

app.Run();
