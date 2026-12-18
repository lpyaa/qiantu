@echo off
setlocal
cd /d "%~dp0"
docker info >nul 2>&1 || (echo Start Docker Desktop first. & pause & exit /b 1)
if not exist .env (
  powershell.exe -NoProfile -Command "Set-Content -LiteralPath .env -Encoding ASCII -Value ('DB_PASSWORD=' + [Guid]::NewGuid().ToString('N'))"
  if errorlevel 1 exit /b 1
)
docker compose up -d --build
if errorlevel 1 (pause & exit /b 1)
docker compose port web 80
echo Open http://127.0.0.1:8090 after startup unless you changed WEB_PORT.
pause
