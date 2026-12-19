
# ==========================================================
# Pace & Reset - ASP.NET Core .NET 10
# Multi-platform build: Linux ARM64 / AMD64
#
# Author: Syahmul
# ==========================================================

# Run the SDK on the builder's native architecture.
FROM --platform=$BUILDPLATFORM mcr.microsoft.com/dotnet/sdk:10.0 AS build

ARG TARGETARCH

WORKDIR /src

# Copy project definition first for layer caching.
COPY PaceAndReset.Api.csproj ./

# Restore dependencies for the target architecture.
RUN dotnet restore PaceAndReset.Api.csproj -a $TARGETARCH

# Copy source code.
COPY . ./

# Publish for the target architecture.
RUN dotnet publish PaceAndReset.Api.csproj \
    -c Release \
    -a $TARGETARCH \
    -o /app/publish \
    --no-restore \
    /p:UseAppHost=false

# Final runtime image uses the requested target architecture.
FROM mcr.microsoft.com/dotnet/aspnet:10.0 AS runtime

WORKDIR /app

ENV ASPNETCORE_URLS=http://+:8080

EXPOSE 8080

COPY --from=build /app/publish ./

ENTRYPOINT ["dotnet", "PaceAndReset.Api.dll"]
