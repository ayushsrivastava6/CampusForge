# Architecture

Browser → REST / WebSocket → Spring Boot modular monolith → PostgreSQL.
Later: backend → internal FastAPI recommendation service (optional); embeddings stored in pgvector if justified.

## Modules
auth, profiles, projects, applications, memberships, workspace (tasks), messaging, notifications, recommendations, integrations.
Each backend module owns its service, persistence, DTOs and controller; cross-module writes use explicit service interfaces. Keep transactions at application service boundaries.

## Data model
- User(id, email unique, passwordHash, createdAt)
- Profile(userId PK/FK, displayName, bio, availability, interests, preferredSchedule)
- Skill(id, normalizedName unique); ProfileSkill(profileId, skillId) composite unique
- Project(id, ownerId, title, description, status, capacity, meetingSchedule, createdAt)
- ProjectSkill(projectId, skillId); RoleOpening(id, projectId, title, slots)
- Application(id, projectId, applicantId, roleOpeningId nullable, pitch, status, timestamps), unique(projectId, applicantId)
- Membership(projectId, userId, role, optionalRoleOpeningId, joinedAt), unique(projectId,userId)
- Task(id, projectId, assigneeId nullable, title, description, status, position, updatedAt)
- Message(id, projectId, senderId, body, position, createdAt)
- Notification(id, recipientId, actorId, type, applicationId, readAt, createdAt), unique(recipientId, applicationId, type)
- RepositoryLink(id, projectId, URL)

Project capacity includes the owner. Flyway backfills owner memberships for existing projects, and project creation inserts the owner membership in the same transaction. Applications and project edits share a project row lock before changing status, accepting members, or checking capacity. Acceptance checks both total membership and any requested role's assigned member count, then inserts the membership and updates the application in the same transaction. A general application counts toward team capacity only. Role slots are upper limits within total capacity.

Application transitions are PENDING → ACCEPTED/REJECTED/WITHDRAWN. Project transitions are DRAFT → OPEN → CLOSED/ARCHIVED and CLOSED → ARCHIVED. Closed projects can finish reviewing existing applications. Archived projects cannot add members. Use UUID identifiers and UTC timestamps.

Task assignments and message senders reference membership in the same project. Workspace writes use the project lock so archiving and message rate checks stay consistent with concurrent writes. Boards are ordered by task creation position within each status. The UI polls the active board or conversation every four seconds. Conversation polling uses a forward message cursor, and older history loads separately.

Application and team notifications are database records committed with the corresponding submission, decision, or membership. Queries and read-state updates are scoped to the recipient. The browser polls for inbox changes.

## Security / reliability
Password hashing with Spring Security; short-lived JWT access tokens; define refresh and revocation before implementing. Validate tokens, CORS, object-level permissions and DTO fields. Rate-limit authentication and messaging. Avoid sensitive payloads in logs. Use Flyway migrations, database constraints, pagination and transaction tests. WebSocket subscriptions and sends require membership. Start with polling notifications until real-time transport is needed.

## Risks
Scope creep: deliver core workflow before chat and AI.
Concurrency: transaction tests for final seat.
Cold start: show the newest eligible open projects with an availability-of-seats explanation. The recommendation endpoint ranks all eligible projects in a read-only database snapshot and returns a bounded list. See [ranking rules and evaluation](RECOMMENDATIONS.md).
Privacy: not all profile/contact fields need public exposure.
GitHub OAuth: request minimal scopes and store credentials securely; defer until core works.
