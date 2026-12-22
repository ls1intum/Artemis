<!-- Follow https://docs.artemis.tum.de/developer/development-process#pull-request-readiness -->
<!-- Check completed tasks with [x], leave pending validation unchecked, delete tasks and sections that do not apply, and replace example text. -->
<!-- Use drafts only for unfinished implementations. Open completed work as non-draft so full CI and review bots run. -->
<!-- Set the PR milestone and the "ready for review" label. Replace it with "ready to merge" once all merge requirements hold. -->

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
- [ ] I tested the changes with all affected user roles, including exam mode if it is affected, and describe the evidence below.
- [ ] I followed the [guidelines](https://docs.artemis.tum.de/developer/guidelines/) and added meaningful automated tests.
- [ ] Security: new or changed endpoints and routes check the roles and the ids of the request, and tests cover a refused request ([security guideline](https://docs.artemis.tum.de/developer/guidelines/security)).
- [ ] Performance: database and REST calls stay fast and load only the needed data in courses with more than 2000 students ([performance guideline](https://docs.artemis.tum.de/developer/guidelines/performance)).
- [ ] UI: I translated new texts into English and German, checked the light and the dark theme, and added screenshots.
- [ ] I updated the affected [documentation](https://docs.artemis.tum.de/developer/guidelines/documentation#keeping-the-documentation-up-to-date).
- [ ] High-risk change: a second person tested it on a test server. <!-- Not required for Artemis maintainers -->

### Steps for Testing
<!-- Steps that others can repeat. State where you tested (locally or on which test server) and what you saw. -->
Prerequisites:
- 1 Instructor
- 1 Student

1. Log in to Artemis
2. ...

**Evidence:**

### Test Coverage
<!-- CI fills in this section. Changed files should have a line coverage above 90% with meaningful assertions. -->

### Screenshots
<!-- Before and after. Remove this section if the UI did not change. -->
