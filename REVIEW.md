# Review rules

These rules apply to every review of a pull request, by people and by AI reviewers. The
[reviewer guidelines](documentation/docs/developer/reviewer-guidelines.mdx) describe the review workflow.

## Start with the scope

Read the [scope contract](documentation/docs/developer/development-process.mdx#scope-contract) in the
linked issue or in the PR description. Judge the change against it:

- Does the change solve the stated problem?
- Does it contain something the contract does not ask for? Ask to remove it or to move it to its own PR.
- Could the same problem be solved with clearly less code? Say how. Too much code is a finding, just like a bug.
- Does it add locks, transactions, retries, constraints, migrations or recovery scripts that the contract
  does not name? Ask why they are needed before reviewing their details.

Check that the PR description fits the change. Mention in the review summary if a task or evidence is missing for an
area the diff touches, or if the description contains generic tasks for areas it does not touch.

## What may block a PR

Request changes or open a review thread only if all three statements are true:

1. **This PR causes it.** The PR introduces the problem or makes it worse. A problem that existed before is not a finding for this PR.
2. **It has a realistic trigger.** You can name the steps with which normal use, or an attacker, reaches it.
   "Two requests could overlap" is not enough without saying who sends them and how that happens in practice.
3. **The impact matters.** It breaks the feature, or it harms security, privacy, stored data, grades, exams or
   performance in large courses. A violated rule in `AGENTS.md` or a failing required check also counts.

Security, data loss, wrong grades and exam failures justify a rare trigger, but not an impossible one.

## Everything else

- Put minor suggestions into one short, non-blocking list in the review summary. Do not open threads for them.
- Leave out style preferences, hypothetical future needs and anything a linter already checks.
- If a real problem is outside the scope, suggest an issue. Do not ask for the fix in this PR.
- Do not suggest a fix that is larger or riskier than the problem. Prefer the simplest fix, including removing code.

## Later rounds

Review the whole change once. In later rounds, check the fixes and the code that is new since the last review.
Raise a finding on code you have already reviewed only if it meets all three conditions above and concerns
security, data loss, grades or exams.

Accept "out of scope" and "accepted risk" with a short reason as an answer, and resolve the thread. If you
disagree, ask a maintainer to decide instead of asking again.
