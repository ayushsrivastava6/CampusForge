# Proposed API v1
All paths below are relative to /api/v1. JSON DTOs; use consistent errors (status, code, message, fieldErrors), bounded pagination and ISO-8601 UTC timestamps.

| Method | Path | Authorization |
|---|---|---|
| POST | /auth/register | Public |
| POST | /auth/login | Public |
| GET/PATCH | /me/profile | Current user |
| GET/POST/DELETE | /me/profile/photo | Current user |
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
| GET | /me/notifications/unread-count | Recipient |
| PATCH | /me/notifications/{id} | Recipient |
| GET | /me/recommendations | Current student |
| POST | /me/resume/skills | Current student |
| GET | /projects/{id}/recruiting | Project owner |
| POST | /projects/{id}/repository-links | Owner; later |

## Identity

- Registration accepts `email` and a `password` of 12–128 characters and returns 201 with `id`, `email`, and `createdAt`. Emails are trimmed and case-insensitive. Duplicate registration returns 409.
- Login accepts `email` and `password` and returns `accessToken`, `tokenType` (`Bearer`), and `expiresIn` (900 seconds). Invalid credentials return 401. Send the token in the `Authorization` header for profile requests. The React app keeps it in memory and clears it on sign-out or reload. Tokens expire after 15 minutes and sign-in is required again. Server-side revocation and token refresh are deferred.
- Profile GET returns `userId`, `displayName`, `bio`, `availability`, `interests`, `skills`, `preferredSchedule`, `recruitingVisible`, and the profile details below. PATCH returns the saved profile. `userId` and `photoVersion` are read-only. Missing or null fields preserve stored values. Send an empty string to clear a text field or an empty array to clear skills. Skills are lowercase, whitespace-normalized, and deduplicated.
- Profile limits are 80 characters for the display name, 500 for the bio, 120 for availability, and 250 for interests. A profile supports up to 20 skills with up to 50 characters per skill.
- Optional profile details include `collegeName` (160 characters), `rollNumber` (50), `academicYear` (40), `companyName` (160), and `jobRole` (100). Both sets may be filled in. They are returned only in the signed-in user's profile and are excluded from recruitment and project APIs.
- POST a multipart `file` to `/me/profile/photo`. It accepts JPEG or PNG up to 2 MB and 4096 pixels per side. The server crops and stores a PNG up to 256 × 256 pixels. POST returns `photoVersion`, also returned by the profile endpoint. GET returns the current PNG with `Cache-Control: no-store`, or 404 when absent. DELETE removes it and returns a null `photoVersion`.
- Register and login share a per-minute limit of 12 requests per source address and 120 per server instance. A rate-limited request returns 429 and a `Retry-After` header. Deployments behind a proxy should apply client-aware throttling at the proxy.
- The browser uses the same origin for UI and API. Vite proxies API calls during development. Serve API and frontend over HTTPS on the same origin in a deployment.

## Projects

- Create a draft with `title` (1–120 characters), `description` (1–3,000 characters), and `capacity` (1–50 people, including the owner). Optional `requiredSkills` accepts up to 20 skill names, normalized through the same catalog as profile skills. Optional `roles` accepts up to 20 objects with a `title` (1–80 characters) and `slots` (1–49). Role titles must be unique within a project, and total role slots must fit in the capacity after reserving the owner's seat.
- Optional `meetingSchedule` accepts the same values as the profile preference. Creation returns 201 and the saved project. Responses include `id`, `ownerId`, `status`, `createdAt`, and the project fields above. Each saved role also has an `id`.
- Optional `repositoryUrl` accepts an HTTPS GitHub repository URL in the form `https://github.com/owner/repository`. Project responses include the saved URL and use an empty string when absent. Only the project owner may edit it. Omit it or send null to preserve it on PATCH, or send an empty string to clear it. The link follows the project’s existing visibility and GitHub controls access to private repositories.
- Owners can PATCH project fields and `status`. Omitted or null values preserve stored values. A supplied skills or roles list replaces the existing list. Send an empty array to clear it. Drafts can be published (`OPEN`). Open projects can be closed or archived, and closed projects can be archived. Archived projects are read-only. Invalid transitions return 409.
- Discovery returns only open projects. It accepts a case-insensitive substring `query` for the title or description, plus exact normalized `skill` and `role` filters. The owner list returns the signed-in student's projects in all statuses. Both lists return `items`, zero-based `page` (default 0, maximum 10,000), `size` (default 12, maximum 50), and `hasNext`, ordered by newest creation time and descending ID as a tiebreaker.
- Responses include `memberCount` and `viewerRole` (`OWNER`, `MEMBER`, or null). A signed-in student outside the team receives 404 for any unpublished, closed, or archived project. Project edits require ownership. Capacity cannot fall below current membership, role slots cannot fall below current assignments, and a role with application history cannot be removed.

## Applications and teams

- Submit a 1–1,000-character `pitch` and an optional `roleOpeningId` for the same project. Submission returns 201 with a `PENDING` application. Only an open project can receive applications. Owners cannot apply to their own project. Each student can apply at most once per project, including after withdrawal or rejection. Duplicate applications, full teams, and full roles return 409.
- Owners list applications for their project. Students list their own via `/me/applications`, optionally filtered by `projectId`. Both lists use the project pagination shape. Applications include status, pitch, the applicant's display name, the project and optional role, and UTC creation and update timestamps. Lists are ordered by newest submission then descending ID.
- PATCH accepts `status`. The applicant can withdraw a pending application. The owner can reject or accept it. Acceptance is available on open and closed projects and creates membership in the same transaction. Archived projects cannot add members. Existing pending applications can still be rejected or withdrawn.
- The project owner counts toward total capacity. An accepted application for a specific role also counts against that role's slot limit. General applications count only toward total capacity. Role slots do not reserve seats. A capacity or state conflict returns 409 and leaves the application unchanged.
- The team roster returns member IDs, display names, team roles, optional role titles, and join timestamps. Only team members can read it. Existing Phase 3 projects receive owner memberships during migration.

## Workspace

- `GET /me/projects?includeJoined=true` lists all projects where the signed-in student is a team member, including owned projects and archived workspaces. The default still lists owned projects only.
- Task and message endpoints require current project membership. An authenticated outsider receives 404, including when the project is open. Task IDs and message cursors must belong to the project in the URL. Members can read archived workspaces, and writes return 409.
- Create tasks with `title` (1–120 characters) and optional `description` (up to 2,000 characters) and `assigneeId`. Tasks start in `TODO`. PATCH can edit those fields and move a task to `TODO`, `IN_PROGRESS`, or `DONE`. Send `unassign: true` to clear an assignee. Only current members can be assigned. GET accepts the usual project paging parameters and an optional `status` filter. Tasks in each column are shown in creation order.
- Send messages with plain-text `body` (1–2,000 characters). The sender comes from the signed-in account. Each member can send up to 20 messages per minute per project. Additional sends return 429.
- GET messages returns `items` in chronological order and `hasMore`. Default size is 30 (maximum 50). With no cursor it returns the latest messages. Supply either `before` to load an older page or `after` to fetch new messages, using the ID of a message from the same project. `hasMore` refers to the requested direction.

## Notifications

- The inbox records new applications and withdrawals for project owners, acceptances and rejections for applicants, and new team members for existing teammates. The acceptance notice confirms membership. The owner who accepted the application does not receive a separate team notice.
- GET lists only the signed-in student's notifications. It accepts the project pagination parameters and optional `unreadOnly=true`. Results sort by newest creation time then descending ID. Each item includes its type, project ID and title, actor display name, timestamps, and an application ID on application notices.
- GET `/me/notifications/unread-count` returns `{ "unreadCount": number }`. The app polls the count and the open inbox every eight seconds.
- PATCH accepts `{ "read": true }` or `{ "read": false }`. Marking a notification read again preserves the first read timestamp. Marking it unread clears `readAt`. Missing or other students' IDs return 404.
- Notifications are created in the same transaction as each successful action. The migration starts with an empty inbox for existing activity.

## Recommendations

- `GET /me/recommendations` returns `items` for the signed-in student. Set `limit` from 1 to 24 (default 12). Projects must be open and have room. The list excludes projects the student owns, has joined, or has already applied to.
- Each item includes the project, its remaining seats, a 0–100 score, and reasons with a kind, points, and display text. A zero score has an `OPEN_PROJECT` reason. Results sort by score, newest creation time, then descending project ID.
- Profile `preferredSchedule` and project `meetingSchedule` accept `UNSPECIFIED`, `FLEXIBLE`, `WEEKDAY_DAYTIME`, `WEEKDAY_EVENINGS`, or `WEEKENDS`. Existing records default to `UNSPECIFIED`. Set that value explicitly to clear a preference. Profile `availability` remains editable text.
- See [ranking rules and evaluation](RECOMMENDATIONS.md).

## Recruiting and resume skills

See [Recruiting and resume skill import](RECRUITING.md) for request formats, opt-in visibility, and teammate ranking.

## Later endpoints

Repository links are reserved for a later phase.
