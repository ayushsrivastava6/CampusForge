# CampusForge
Student collaboration platform. Phase 1 foundation; no real authentication or project features yet.

## Windows development
From repository root, copy the template and edit its password:
```powershell
Copy-Item .env.example .env
notepad .env
docker compose up -d --wait
```
Then open a separate terminal in the root, load the local database variables and start the backend:
```powershell
Get-Content .env | ForEach-Object { if ($_ -match '^([^=]+)=(.*)$') { [Environment]::SetEnvironmentVariable($matches[1], $matches[2], 'Process') } }
cd backend
.\mvnw.cmd spring-boot:run
```
Open another terminal:
```powershell
cd frontend
npm ci
npm run dev
```
Open http://localhost:5173 and check http://localhost:8080/actuator/health.
Run backend tests with Docker running: `cd backend; .\mvnw.cmd verify`.
Run frontend build: `cd frontend; npm run build`.
Stop database from root: `docker compose down` (retains data).

## Architecture
See docs/MVP.md, docs/ARCHITECTURE.md, docs/API.md and docs/ROADMAP.md.
