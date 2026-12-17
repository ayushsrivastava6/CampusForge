# CampusForge

CampusForge helps computer science students find teammates for college projects. Project owners list the roles they need. Students browse by skill, apply for a role, and get access to the team's task board and messages when the owner accepts.

[Live demo](https://campusforge-demo.onrender.com/) · [Deployed source code](https://github.com/ayushsrivastava6/CampusForge/tree/release/campusforge-demo/CampusForge) · [Setup and release guide](https://github.com/ayushsrivastava6/CampusForge/blob/release/campusforge-demo/CampusForge/docs/RELEASE.md)

The free Render instance may show a loading screen after inactivity. Allow a minute or two for it to wake up.

## Screenshots

### Discover projects

Browse open projects and see their required skills and available seats.

![Three Discover cards with pixel art for a coding lab, a campus map, and an events calendar](docs/screenshots/campusforge-discover.jpg)

### Project recommendations

See why an open project matches your profile.

![Two recommended projects with reasons based on skills, interests, and meeting time](docs/screenshots/campusforge-recommendations.jpg)

### Owner recruiting

Review applications and see suggested teammates alongside remaining role slots.

![An owner reviewing applications alongside open roles and a suggested teammate](docs/screenshots/campusforge-recruiting.jpg)

### Team workspace

Collaborate in a private workspace with a task board and team messages.

![A team task board with items in To Do, In Progress, and Done](docs/screenshots/campusforge-team-workspace.jpg)

## Try the core workflow

1. **Publish as an owner.** Create an account, then open **My projects → New project**. Add a title, a description, at least one open role, and a required skill such as React. Save the draft and publish it.
2. **Discover and apply as a student.** In a separate browser window, create a second account and add React to its profile. Open **Recommended** to see the project and why it matched, then submit an application.
3. **Accept and collaborate.** Switch to the owner's account and accept the application in **Recruiting**. The student can then open **Workspaces**, update tasks on the board, and send a message.

The app also supports GitHub repository links, light and dark themes, profile photos, and optional student or professional profile details. Use fictional details and sample resumes when trying the public demo.

## Architecture

```mermaid
flowchart LR
    UI["React + TypeScript"] -->|"Same-origin REST API"| API["Spring Boot · Java 21"]
    API --> DB[("Neon PostgreSQL")]
    Flyway["Flyway migrations"] --> DB
```

The Docker build packages the React frontend with Spring Boot. Render serves both over HTTPS from the same origin. The backend keeps recruitment, membership, and workspace access in one application so accepting an applicant and granting access can use the same database transaction.

- **Seat limits under concurrency.** Accepting an application takes a database row lock on the project, checks both team capacity and the selected role's remaining slots, and writes membership and the application decision in one transaction. The integration suite exercises two concurrent acceptances competing for the final seat.
- **Private workspaces.** The backend checks project membership before serving workspace tasks or messages. Notifications are scoped to their recipient.
- **Explainable matching.** Project recommendations score skill overlap, interests, and meeting time. Owner-facing recruiting also uses a small supervised classifier to recognize related skill areas. The resume parser suggests catalog skills from text-based files, and the student chooses which skills to save. Owners make all application decisions.
- **Resume privacy.** The server extracts skill suggestions during the upload request and discards the file. Only the skills a student chooses to save become part of their profile.

[API reference](https://github.com/ayushsrivastava6/CampusForge/blob/release/campusforge-demo/CampusForge/docs/API.md) · [Project ranking rules and evaluation](https://github.com/ayushsrivastava6/CampusForge/blob/release/campusforge-demo/CampusForge/docs/RECOMMENDATIONS.md) · [Recruiting and resume parsing](https://github.com/ayushsrivastava6/CampusForge/blob/release/campusforge-demo/CampusForge/docs/RECRUITING.md)

## Verification and current limits

- GitHub Actions runs backend integration tests, builds the frontend, and starts the Docker release. The release check exercises the application-to-workspace flow and rehearses a PostgreSQL backup restore. [Release branch CI](https://github.com/ayushsrivastava6/CampusForge/actions/workflows/ci.yml?query=branch%3Arelease%2Fcampusforge-demo)
- The project ranker returned a relevant result in all 9 top-three positions across 3 fictional profiles. This measures regression behavior on a small fixture. The rankings still need evaluation with representative student data. [Evaluation fixture](https://github.com/ayushsrivastava6/CampusForge/blob/release/campusforge-demo/CampusForge/backend/src/test/resources/recommendations/labeled-matches.json)
- The deployed MVP uses polling for workspace updates and notifications. GitHub integration consists of repository links attached to projects.

## Run it locally

Use the `release/campusforge-demo` branch. Run the backend tests with the Maven wrapper and Docker, and build the frontend with `npm run build`. The setup guide includes the full Windows commands and environment variables. [Local development setup](https://github.com/ayushsrivastava6/CampusForge/blob/release/campusforge-demo/CampusForge/docs/DEVELOPMENT.md)
