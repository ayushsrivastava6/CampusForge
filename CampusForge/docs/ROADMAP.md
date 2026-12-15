# Delivery milestones

1. Foundation: initialize Spring Boot and React separately, PostgreSQL via Docker Compose, Flyway, CI, health endpoint. Exit: both applications build and database-backed integration test runs.
2. Identity: registration, login, profile and skills. Exit: validation, duplicate email, authentication and unauthorized-access tests.
3. Projects: publish, discover, paginate, filter. Exit: owner and visibility tests plus working UI.
4. Applications and teams: apply, decide, membership. Exit: end-to-end owner/applicant workflow and concurrent final-seat test.
5. Workspace: task board and messages. Exit: two members can collaborate; outsiders cannot read/write.
6. Notifications: persisted application/team events; optional WebSockets. Exit: correct recipient and unread state.
7. Recommendations: deterministic baseline, evaluation set, then optional semantic matching. Exit: documented ranking metrics and explanations.
8. GitHub links/integration and hardening: deploy, accessibility, logging, backups, documentation and demo.

Phases 1 through 6 are verified. Phase 7 adds rule-based project recommendations and a labeled ranking evaluation.

Phase 8 uses owner-managed GitHub repository links. See the [release guide](RELEASE.md) for deployment, accessibility checks, logging, backup verification, and the demo walkthrough.
