using System.Text.Json;
using System.Text.Json.Serialization;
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
builder.Services.AddScoped<DemoSeeder>();

var app = builder.Build();

if (app.Environment.IsDevelopment())
{
    app.MapOpenApi();
}

// No HTTPS redirect: the Android emulator talks to the API over plain HTTP at
// http://10.0.2.2:<port>. HTTPS would require a trusted cert on the emulator.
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
