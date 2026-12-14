# Rule-based project recommendations

The feed ranks open projects with seats available to the signed-in student. It excludes owned projects, existing memberships, and any previous application, including withdrawals and rejections. A student can still browse all open projects in Discover.

## Scoring

| Signal | Points | Explanation |
|---|---:|---|
| Required skills | 0–60 | Integer part of 60 × matching skills ÷ required skills. The reason names the matched skills and gives the counts. Projects with no required skills earn zero skill points. |
| Interests | 0–25 | Five points for each distinct interest word found in the title or description, capped at the first five alphabetical matches. Matching is case-insensitive and uses whole words of at least three characters. Common connective words are ignored. |
| Meeting time | 0 or 15 | The student and project selected the same specific category, such as weekends. Flexible and unspecified settings earn zero. Free-text availability stays as profile information. |

Each positive reason contributes exactly its displayed API points. Zero-point projects receive a neutral reason that they have room for new members. Results sort by total score, newest creation time, then descending project UUID. Scores are deterministic for a fixed data snapshot.

The endpoint ranks all eligible projects before applying the requested result limit. This preserves rank order even when the best fit is an older project. The implementation loads the eligible candidates into memory per request, which targets the current MVP data size.

## Labeled evaluation

The [fixture](../backend/src/test/resources/recommendations/labeled-matches.json) contains six fictional projects and three fictional student profiles. Labels use 2 for a strong match, 1 for a relevant match, and 0 for a weak match. Each profile labels all six projects.

| Metric | Calculation | Fixture result |
|---|---|---:|
| Precision@3 | Top-three projects labeled 1 or 2 ÷ all top-three positions | 9/9 (100%) |
| Strong first result | Profiles whose first project is labeled 2 ÷ evaluated profiles | 3/3 (100%) |

Run the evaluation from `backend` with `./mvnw -Dtest=ProjectRankerTest test` or `.\mvnw.cmd -Dtest=ProjectRankerTest test` on Windows. The same tests check reason text, exact word matching, score caps, and cold-start ties. The PostgreSQL integration suite checks authentication, personalized ordering, explanations, and eligibility against data created through the application API.

This small synthetic set measures regression behavior. A claim about recommendation quality for real students requires a larger, representative labeled set.
