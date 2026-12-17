# Recruiting and resume skill import

**Recruiting** lists projects you own, the team and role seats available, and incoming applications. Suggested teammates appear for open projects with room. The application review controls use the existing approval flow.

Students can upload a text-based PDF, DOCX, or UTF-8 TXT resume from **Profile**. The parser recognizes technical skills from its catalog and returns suggestions. Students select which skills to add and then save the profile. PDF scans without selectable text need a text version. Uploads are limited to 2 MB and PDFs to 12 pages. Files and extracted text are processed locally and discarded after parsing. CampusForge stores the skills a student saves in the same profile skill list as manually entered skills.

Students can opt into suggestions from **Profile**. Turning it off removes them from subsequent suggestions. Owners receive a display name and match reasons. Suggested people are separate from existing project applicants and members. The model has no access to the original resume, contact details, or application decisions.

## Ranking

- Exact required-skill coverage contributes up to 60 points.
- A locally trained supervised text classifier maps skill names into technical areas. It learns a word-vector centroid for each area from the labeled examples in [skill-examples.tsv](../backend/src/main/resources/recruiting/skill-examples.tsv) and uses cosine similarity to recognize related skills. A shared area for a missing required skill and a different approved profile skill adds 10 points, capped at 25.
- Matching specific meeting-time preferences adds 15 points. A skill match is required for inclusion. Ties are resolved by student ID.
- The model ranks suggestions for exploration. Owners make all acceptance and rejection decisions. The vocabulary is intentionally small, and model quality has only been checked on synthetic cases. Phase 7 project recommendations retain their existing rule-based scoring.

## API

- PATCH `/api/v1/me/profile` accepts the optional boolean `recruitingVisible`; existing profiles default to false.
- POST `/api/v1/me/resume/skills` accepts multipart field `file` from a signed-in student and returns `{ "skills": [...] }`. It does not modify the profile.
- GET `/api/v1/projects/{id}/recruiting` gives the owner remaining seats, configured role availability, and up to 12 suggestions.
