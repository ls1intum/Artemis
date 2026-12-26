<!--
This template is a starting point, not a form. Write the description for this change and keep it as short as the change allows.
Delete everything that does not help the reviewers of this PR. See https://docs.artemis.tum.de/developer/development-process#pull-request-readiness
Use drafts only for unfinished implementations. Set the PR milestone and the "ready for review" label.
-->

### Summary
<!-- One or two sentences that a user of Artemis understands. -->

### Motivation and Context
<!-- Which problem does this solve, for whom, and how do we know about it? -->

### Scope
<!-- Link the issue with the scope contract, e.g. "Fixes #1234". For a small fix without an issue, fill in the points below instead. -->
<!-- See https://docs.artemis.tum.de/developer/development-process#scope-contract -->
- **Issue with scope contract:** #
- **Done when:**
- **Out of scope:**
- **Risky mechanisms** (locks, transactions, retries, constraints, migrations, recovery scripts, new configuration): none
- **Size:** expected about N, actual M changed lines of production code
- **High-risk** (database, authorization or personal data, exam mode, grading, CI or deployment): no

### Description
<!-- What did you change, and why in this way? Mention known edge cases that you deliberately do not handle in one line each. -->

### Checklist
- [ ] I read the complete diff, can explain every part of it, and removed everything the scope does not need.
<!--
Add a task only if the diff touches its area. Write it for this change and name what you checked,
for example "The new course query loads only the ids; checked with 2000 students" instead of "Performance is good".
- Production code: automated tests cover the change. Also add a level 3 heading "Test Coverage" at the end; CI fills it in.
- User-visible behavior: tested with the affected user roles, including exam mode if it is affected.
- New or changed endpoints or routes: roles and ids are checked, and tests cover a refused request.
  https://docs.artemis.tum.de/developer/guidelines/security
- Database queries or REST calls: fast in courses with more than 2000 students.
  https://docs.artemis.tum.de/developer/guidelines/performance
- UI: texts in English and German, light and dark theme. Also add a "Screenshots" section with before and after.
- Behavior that is documented: documentation updated.
- High-risk change by an author who is not an Artemis maintainer: a second person tested it on a test server.
-->

### Steps for Testing
<!-- Steps that others can repeat, with the required users and data. For changes without behavior, say how to check them. -->

**Evidence:** <!-- Where did you test (locally or on which test server), and what did you see? Which checks did you run? -->
