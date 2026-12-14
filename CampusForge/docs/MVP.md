# MVP requirements

## Users and journeys
1. Student registers, signs in, creates profile with skills, interests and availability.
2. Student publishes a project with description, desired skills, open roles and capacity.
3. Another student discovers projects using filters and applies with a short pitch.
4. Owner reviews pending applications, accepts/rejects; acceptance creates membership atomically.
5. Members access a private workspace, create and move tasks through To Do / In Progress / Done, and exchange messages.
6. Students see relevant application and team notifications.
7. Later: recommendations rank eligible projects using skill fit, interests and availability; GitHub repository links and optional authorized integration.

## Acceptance criteria
- Anonymous users cannot mutate data; private workspace resources require membership.
- A student cannot apply twice to the same project or apply to their own project.
- Only owner can decide pending applications; concurrent acceptance cannot exceed capacity.
- Project discovery excludes private/archived projects; filters and pagination work.
- Task and message operations are restricted to project members.
- Notifications are visible only to their recipient.
- Recommendations are explainable and not required for the core workflow.

## Scope exclusions
No video/voice, hosted editor, social feed, mobile app, chatbot or early microservices.
