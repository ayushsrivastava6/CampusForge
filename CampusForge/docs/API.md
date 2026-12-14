# Proposed API v1
All paths below are relative to /api/v1. JSON DTOs; use consistent errors (status, code, message, fieldErrors), bounded pagination and ISO-8601 UTC timestamps.

| Method | Path | Authorization |
|---|---|---|
| POST | /auth/register | Public |
| POST | /auth/login | Public |
| GET/PATCH | /me/profile | Current user |
| GET | /projects | Authenticated; open projects |
| POST | /projects | Authenticated |
| GET | /projects/{id} | Open project or member |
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

Discovery filters: skill, query, role, page, size; stable sort by createdAt then id.
Registration: email, password; profile updated separately.
Project creation: title, description, capacity, requiredSkillIds; initial status DRAFT.
Application creation: pitch and optional roleOpeningId. Decision body: status. Return 409 for duplicate or capacity/state conflict, 403 for forbidden action, 404 for unavailable/private resource, 400 for invalid fields. Verify path parent/child ownership for every nested operation.
