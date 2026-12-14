# Proposed API v1
All paths below are relative to /api/v1. JSON DTOs; use consistent errors (status, code, message, fieldErrors), bounded pagination and ISO-8601 UTC timestamps.

| Method | Path | Authorization |
|---|---|---|
| POST | /auth/register | Public |
| POST | /auth/login | Public |
| GET/PATCH | /me/profile | Current user |
| GET | /projects | Authenticated; open projects |
| POST | /projects | Authenticated |
| GET | /projects/{id} | Authenticated for open projects; team members for other statuses |
| GET | /me/projects | Current owner |
| PATCH | /projects/{id} | Owner |
| POST | /projects/{id}/applications | Non-owner student |
| GET | /projects/{id}/applications | Owner |
| GET | /me/applications | Current user |
| PATCH | /projects/{id}/applications/{applicationId} | Owner decision; applicant withdrawal only |
| GET | /projects/{id}/members | Member |
| GET/POST | /projects/{id}/tasks | Member |
| PATCH | /projects/{id}/tasks/{taskId} | Member |
| GET/POST | /projects/{id}/messages | Member |
| GET | /me/notifications | Recipient |
| PATCH | /me/notifications/{id} | Recipient |
| GET | /me/recommendations | Later |
| POST | /projects/{id}/repository-links | Owner; later |

## Identity

- Registration accepts `email` and a `password` of 12–128 characters and returns 201 with `id`, `email`, and `createdAt`. Emails are trimmed and case-insensitive. Duplicate registration returns 409.
- Login accepts `email` and `password` and returns `accessToken`, `tokenType` (`Bearer`), and `expiresIn` (900 seconds). Invalid credentials return 401. Send the token in the `Authorization` header for profile requests. The React app keeps it in memory and clears it on sign-out or reload. Tokens expire after 15 minutes and sign-in is required again. Server-side revocation and token refresh are deferred.
- Profile GET returns `userId`, `displayName`, `bio`, `availability`, `interests`, and `skills`. PATCH accepts the same fields except `userId` and returns the saved profile. Missing or null fields preserve stored values. Send an empty string to clear a text field or an empty array to clear skills. Skills are lowercase, whitespace-normalized, and deduplicated.
- Profile limits are 80 characters for the display name, 500 for the bio, 120 for availability, and 250 for interests. A profile supports up to 20 skills with up to 50 characters per skill.
- Register and login share a per-minute limit of 12 requests per source address and 120 per server instance. A rate-limited request returns 429 and a `Retry-After` header. Deployments behind a proxy should apply client-aware throttling at the proxy.
- The browser uses the same origin for UI and API. Vite proxies API calls during development. Serve API and frontend over HTTPS on the same origin in a deployment.

## Projects

- Create a draft with `title` (1–120 characters), `description` (1–3,000 characters), and `capacity` (1–50 people, including the owner). Optional `requiredSkills` accepts up to 20 skill names, normalized through the same catalog as profile skills. Optional `roles` accepts up to 20 objects with a `title` (1–80 characters) and `slots` (1–49). Role titles must be unique within a project, and total role slots must fit in the capacity after reserving the owner's seat.
- Creation returns 201 and the saved project. Responses include `id`, `ownerId`, `status`, `createdAt`, and the project fields above. Each saved role also has an `id`.
- Owners can PATCH project fields and `status`. Omitted or null values preserve stored values. A supplied skills or roles list replaces the existing list. Send an empty array to clear it. Drafts can be published (`OPEN`). Open projects can be closed or archived, and closed projects can be archived. Archived projects are read-only. Invalid transitions return 409.
- Discovery returns only open projects. It accepts a case-insensitive substring `query` for the title or description, plus exact normalized `skill` and `role` filters. The owner list returns the signed-in student's projects in all statuses. Both lists return `items`, zero-based `page` (default 0, maximum 10,000), `size` (default 12, maximum 50), and `hasNext`, ordered by newest creation time and descending ID as a tiebreaker.
- Responses include `memberCount` and `viewerRole` (`OWNER`, `MEMBER`, or null). A signed-in student outside the team receives 404 for any unpublished, closed, or archived project. Project edits require ownership. Capacity cannot fall below current membership, role slots cannot fall below current assignments, and a role with application history cannot be removed.

## Applications and teams

- Submit a 1–1,000-character `pitch` and an optional `roleOpeningId` for the same project. Submission returns 201 with a `PENDING` application. Only an open project can receive applications. Owners cannot apply to their own project. Each student can apply at most once per project, including after withdrawal or rejection. Duplicate applications, full teams, and full roles return 409.
- Owners list applications for their project. Students list their own via `/me/applications`, optionally filtered by `projectId`. Both lists use the project pagination shape. Applications include status, pitch, the applicant's display name, the project and optional role, and UTC creation and update timestamps. Lists are ordered by newest submission then descending ID.
- PATCH accepts `status`. The applicant can withdraw a pending application. The owner can reject or accept it. Acceptance is available on open and closed projects and creates membership in the same transaction. Archived projects cannot add members. Existing pending applications can still be rejected or withdrawn.
- The project owner counts toward total capacity. An accepted application for a specific role also counts against that role's slot limit. General applications count only toward total capacity. Role slots do not reserve seats. A capacity or state conflict returns 409 and leaves the application unchanged.
- The team roster returns member IDs, display names, team roles, optional role titles, and join timestamps. Only team members can read it. Existing Phase 3 projects receive owner memberships during migration.

## Later endpoints
Tasks, messages, notifications, recommendations, and repository links are reserved for later phases.
