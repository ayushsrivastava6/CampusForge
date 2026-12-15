# CampusForge
Student collaboration platform. Students can publish and discover projects, apply to join, and collaborate in private team workspaces.

## Windows development
Install JDK 21, Node.js 24, and Docker Desktop. Start Docker Desktop before running the setup or backend tests.

From the `CampusForge` directory containing `compose.yaml`, copy the template and set a local password.
```powershell
Copy-Item .env.example .env
notepad .env
docker compose up -d --wait
```
Open a separate PowerShell terminal in the same directory. Read the credentials and port from the running PostgreSQL container, then start the backend.
```powershell
$containerId = docker compose ps -q postgres
if ($LASTEXITCODE -ne 0 -or -not $containerId) { throw 'Start Compose PostgreSQL first.' }
$containerJson = docker inspect --format '{{json .}}' $containerId
if ($LASTEXITCODE -ne 0) { throw 'Could not read the PostgreSQL container configuration.' }
$postgres = $containerJson | ConvertFrom-Json
$postgresEnv = @{}
foreach ($entry in $postgres.Config.Env) {
    $name, $value = $entry -split '=', 2
    $postgresEnv[$name] = $value
}
$port = $postgres.NetworkSettings.Ports.'5432/tcp'[0].HostPort
$env:DATABASE_URL = "jdbc:postgresql://127.0.0.1:${port}/$($postgresEnv.POSTGRES_DB)"
$env:DATABASE_USER = $postgresEnv.POSTGRES_USER
$env:DATABASE_PASSWORD = $postgresEnv.POSTGRES_PASSWORD
$env:CAMPUSFORGE_JWT_SECRET = [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
cd backend
.\mvnw.cmd spring-boot:run
```
Open another PowerShell terminal in the directory containing `compose.yaml`.
```powershell
cd frontend
npm.cmd ci
npm.cmd run dev
```
Open http://localhost:5173, create an account and sign in. Use Profile to save your skills, My projects to create and publish a draft, and Discover to find and apply to open projects. Review incoming applications under the project in My projects. Track your own applications and view accepted teams in My applications. Open My workspaces to create or move tasks and read or send team messages. Open Notifications to review application and team updates. Use Recommended to see open projects ranked with reasons based on the skills, interests, and preferred meeting time in your profile. In Profile, you can upload a resume to review suggested skills and opt into teammate suggestions. Open Recruiting to review applications, seats, and related-skill matches for projects you own. The local signing key above changes each time you run the setup. That expires existing access tokens immediately after a backend restart. Check backend health at http://localhost:8080/actuator/health.

If port 5432 is occupied, set `DATABASE_PORT` in `.env` before starting Compose. If port 8080 is occupied, set `$env:SERVER_PORT = 8081` before starting Spring Boot and `$env:CAMPUSFORGE_BACKEND_URL = 'http://localhost:8081'` before starting Vite.
With Docker running, run `.\mvnw.cmd verify` from `backend`.
Run `npm.cmd run build` from `frontend`.
Run `docker compose down` from the directory containing `compose.yaml` to stop PostgreSQL and retain its data.

## Release and demo

Use the [release guide](docs/RELEASE.md) to build and deploy the application, back up and verify the database, or run the demo walkthrough. Project owners can add a GitHub repository URL when creating or editing a project.

## Architecture
See docs/MVP.md, docs/ARCHITECTURE.md, docs/API.md and docs/ROADMAP.md.
