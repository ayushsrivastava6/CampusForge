# Architecture

Browser → REST / WebSocket → Spring Boot modular monolith → PostgreSQL.
Later: backend → internal FastAPI recommendation service (optional); embeddings stored in pgvector if justified.

## Modules
auth, profiles, projects, applications, memberships, workspace (tasks), messaging, notifications, recommendations, integrations.
Each backend module owns its service, persistence, DTOs and controller; cross-module writes use explicit service interfaces. Keep transactions at application service boundaries.

## Data model
- User(id, email unique, passwordHash, createdAt)
- Profile(userId PK/FK, displayName, bio, availability)
- Skill(id, normalizedName unique); ProfileSkill(profileId, skillId) composite unique
- Project(id, ownerId, title, description, status, capacity, createdAt)
- ProjectSkill(projectId, skillId); RoleOpening(id, projectId, title, slots)
- Application(id, projectId, applicantId, roleOpeningId nullable, pitch, status, timestamps), unique(projectId, applicantId)
- Membership(projectId, userId, role, joinedAt), unique(projectId,userId)
- Task(id, projectId, assigneeId nullable, title, description, status, position, updatedAt)
- Message(id, projectId, senderId, body, createdAt)
- Notification(id, recipientId, type, resourceId, readAt, createdAt)
- RepositoryLink(id, projectId, URL)

Project capacity includes the owner. Phase 3 stores the owner on the project. Phase 4 must create owner memberships for existing projects and create both records together for new projects. Phase 3 reserves one space for the owner and requires the sum of planned role slots to fit within the remaining capacity. Apply transaction row lock on project before checking seats and accepting. Status transitions: application PENDING → ACCEPTED/REJECTED/WITHDRAWN; project DRAFT → OPEN → CLOSED/ARCHIVED, with CLOSED also allowed to transition to ARCHIVED. Define role assignment and seat checks with applications and membership. Use UUID identifiers and UTC timestamps.

## Security / reliability
Password hashing with Spring Security; short-lived JWT access tokens; define refresh and revocation before implementing. Validate tokens, CORS, object-level permissions and DTO fields. Rate-limit authentication and messaging. Avoid sensitive payloads in logs. Use Flyway migrations, database constraints, pagination and transaction tests. WebSocket subscriptions and sends require membership. Start with polling notifications until real-time transport is needed.

## Risks
Scope creep: deliver core workflow before chat and AI.
Concurrency: transaction tests for final seat.
Cold start: deterministic skill overlap and filters; evaluate ranking against labeled examples.
Privacy: not all profile/contact fields need public exposure.
GitHub OAuth: request minimal scopes and store credentials securely; defer until core works.
