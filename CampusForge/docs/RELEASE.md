# CampusForge release

The release JAR serves the React build and API from one origin. The application uses PostgreSQL for projects, workspaces, profiles, and photos. Build images with the release Compose file from the directory containing `compose.yaml`.

## Deploy

1. Copy `.env.example` to `.env` on the host. Set a new, unique `DATABASE_PASSWORD` and set `CAMPUSFORGE_JWT_SECRET` to a persistent Base64-encoded key of at least 32 random bytes. Generate one with `openssl rand -base64 32` or with the PowerShell command in the [local development guide](DEVELOPMENT.md). Use `APP_PORT` to choose an unused loopback port.
2. Start the release stack.

   ```sh
   docker compose -f compose.release.yaml config --quiet
   docker compose -f compose.release.yaml up --build --wait
   curl --fail http://127.0.0.1:8080/actuator/health
   ```

3. Configure your host’s HTTPS reverse proxy to serve the public hostname and forward to the application’s loopback port. Have the proxy overwrite the incoming `X-Forwarded-For` and `X-Forwarded-Proto` headers with the client address and HTTPS scheme. Keep the app port on loopback and PostgreSQL on the internal Compose network. Check the sign-in page and health endpoint from the public hostname.
4. Back up PostgreSQL before future upgrades. Rebuild and restart with the same command and keep the same signing key. Flyway runs at startup. Replacing the signing key expires outstanding sessions.

For a Windows release check using a running PostgreSQL instance and the backend environment variables from the [local development guide](DEVELOPMENT.md), build the same JAR without Docker.

```powershell
npm.cmd --prefix frontend ci
npm.cmd --prefix frontend run build
Push-Location backend
.\mvnw.cmd -Prelease clean package
$env:SPRING_PROFILES_ACTIVE = 'production'
$env:SERVER_ADDRESS = '127.0.0.1'
java -jar target/campusforge-0.1.0-SNAPSHOT.jar
Pop-Location
```

In the production profile, API request logs include the method, route pattern, status, and elapsed milliseconds. They omit request bodies, query parameters, credentials, and profile data. Use `docker compose -f compose.release.yaml logs app` to inspect them. The Compose service logs rotate at 10 MB and keep three files.

## Back up and rehearse restore

On a host running the release Compose stack, use Bash to create a compressed PostgreSQL dump and restore it into a disposable database on the same cluster. The verification command displays the restored project count and latest applied migration, then drops the disposable database. Use only a backup you trust.

```sh
backup=$(bash scripts/database-backup.sh backup)
bash scripts/database-backup.sh verify "$backup"
```

Put the backups on encrypted storage outside the release host and choose an interval and retention period for your deployment. Each dump includes account and profile data. If restoring after an incident, restore into a new database, verify the recovered data, then switch the application to it during a maintenance window.

## Demo and release checks

For a human walkthrough, register two fictional accounts. Use the first account to create a project with a GitHub repository URL and publish it. Use the second to open the repository link and apply. Accept the application as the owner, then sign back in as the applicant to open the workspace, add a task, and review the acceptance notification.

Use Tab and Shift+Tab to move among the skip link, navigation, project actions, form controls, and repository link. Check that the link opens in a separate tab and the editor identifies invalid URLs. Repeat on a narrow viewport to check the menu and form layout.

The release smoke test creates throwaway accounts and projects. Run it on a disposable release instance.

```sh
python3 scripts/smoke-release.py http://127.0.0.1:8080
```

Background documentation [Spring Boot static frontend support](https://docs.spring.io/spring-boot/reference/web/servlet.html#welcome-page), [Docker Compose startup and health checks](https://docs.docker.com/compose/how-tos/startup-order/), [PostgreSQL backup](https://www.postgresql.org/docs/17/app-pgdump.html), and [PostgreSQL restore](https://www.postgresql.org/docs/17/app-pgrestore.html).

## Free hosted demo with Render and Neon

Create a Neon Free PostgreSQL 17 project in Singapore and choose the direct connection in Neon's connection dialog. Start with an empty database for the hosted demo. Enter these three values in Render's Blueprint setup. Keep the credentials in the dashboards.

| Variable | Value |
| --- | --- |
| `DATABASE_URL` | `jdbc:postgresql://<neon-host>/<database>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory` |
| `DATABASE_USER` | The Neon role name |
| `DATABASE_PASSWORD` | The password for that role |

Create a Render Blueprint from the GitHub repository, select the branch containing the root `render.yaml`, and use its Free web service. Render generates the JWT signing key. The Blueprint uses the existing Dockerfile and waits for GitHub checks before automatically deploying later commits to the selected branch. The GitHub link is used to build the deployment. Configure access for this repository only.

Once the application reports healthy, open the HTTPS address Render shows and confirm sign-in and discovery. Use fictional accounts and project records for public demonstration. The free web service goes idle and may take about a minute to wake. Upgrade its instance plan when you want an always-on demo.

[Render Blueprint configuration](https://render.com/docs/blueprint-spec), [Render free service limits](https://render.com/docs/free), [Neon free plan](https://neon.com/pricing), and [PostgreSQL JDBC TLS settings](https://jdbc.postgresql.org/documentation/ssl/).
