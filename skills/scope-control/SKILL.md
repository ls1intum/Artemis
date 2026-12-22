---
name: scope-control
description: Keep a feature, bugfix or review follow-up within its agreed scope. Use before implementing a change, when a change grows, and when deciding which review comments to implement.
---

# Keep a change within its scope

A good PR solves one problem with the least code that solves it well. Agents tend to add more: one more edge
case, one more safeguard, one more nearby fix. Each step looks reasonable, but together they turn a small
change into one that nobody can review.

## 1. Find or write the scope contract

Look for a **Scope contract** section in the linked issue. If there is none, draft it:

```markdown
## Scope contract

- **Problem:** what goes wrong or is missing, for whom, and how we know
- **Done when:** the behavior that shows the problem is solved
- **Out of scope:** related things this change does not touch
- **Risky mechanisms:** none, or the ones that are needed and why
- **Expected size:** about N changed lines of production code
```

Count production code only: no tests, documentation, translations or generated files.

The contract belongs in the GitHub issue. A small fix, below about 200 lines and not
[high-risk](../../documentation/docs/developer/development-process.mdx#high-risk-changes), can put it into the
PR description instead. Show the draft to the person you work for before you create or edit an issue, and
before you start to implement. The rules are in the
[development process](../../documentation/docs/developer/development-process.mdx#scope-contract).

Never change the contract to match what you built. If it turns out to be wrong, stop, explain why, and ask.

## 2. Decide about edge cases

Handle an edge case only if at least one statement is true:

- It was observed, for example in a log, a bug report or a failing test.
- Normal use reaches it easily, and you can write down the steps.
- It causes a security or privacy problem, data loss, a wrong grade or a failure during an exam, and it can really happen.

Otherwise, leave the code as it is and mention the case in one line of the PR description. Do not write code,
tests or documentation for it.

## 3. Stop before adding risky mechanisms

Do not add any of these unless the contract names it:

- locks, transactions, atomic update schemes, retries or fallbacks
- database constraints, migrations or data repairs
- recovery scripts, feature flags or configuration options
- new abstractions for a single use

If one seems necessary, first look for a simpler design, such as removing the state that needs protection.
If there is none, stop and ask. Describe the realistic trigger and the simplest alternative. The rules in
`AGENTS.md` still apply, for example that transactions belong in repositories.

## 4. Check the size

Before you open a PR, and after every round of review fixes, compare the change with the contract:

```bash
git fetch origin develop
git diff --shortstat origin/develop...HEAD -- src/main services ':!src/main/webapp/i18n' ':!src/main/resources/i18n' ':!services/**/test/**' ':!*_test.go' ':!src/main/webapp/app/openapi' ':!*.spec.ts'
```

At more than twice the expected size, stop. Remove what the contract does not need, split the PR, or explain
the difference and ask for a new decision.

Read the diff once with this question: which parts could be removed without leaving the problem unsolved?
Remove them.

## 5. Handle review comments

A review comment is a claim to check, not a task to complete. Check it against the code, then against
[REVIEW.md](../../REVIEW.md):

| The comment                                       | What to do                                                                                   |
| ------------------------------------------------- | -------------------------------------------------------------------------------------------- |
| Meets all three conditions for a blocking finding | Fix it in the simplest way, with a test                                                      |
| Is correct and removes code or is a trivial fix   | Fix it                                                                                       |
| Describes a problem that this PR did not cause    | Reply "out of scope" with the reason and resolve the thread. Suggest an issue if it matters. |
| Describes an unlikely case with little impact     | Reply "accepted risk" with the reason and resolve the thread                                 |
| Is wrong                                          | Explain why and resolve the thread                                                           |

If the third round of review still brings new findings in the same area, the design is probably too complex.
Do not add another fix. Stop and propose a simpler design.

## 6. Unrelated problems

If you find an unrelated bug, do not fix it in this PR. Report it to the person you work for and offer to
create an issue. Report security problems privately as described in `.github/SECURITY.md`, never in a public issue.
