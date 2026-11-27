# Agent handbook

This directory explains how to change Myaulex V2 without breaking its lifecycle,
ownership and persistence contracts. It is an engineering handbook, not a list of
completed work or a set of migration requirements.

## Reading order

1. Read the repository `AGENTS.md` and `README.md`.
2. Use [Request map](request-map.md) to find the source, tests and guides for the task.
3. Read [Overview](00-overview.md) and the task-specific guides as needed.
4. Open the referenced current source and tests. Source wins when prose is stale.
5. Before finishing, apply [Consistency checklist](consistency.md) and run the
   narrowest meaningful tests, then the full build when practical.

## Task index

| Task | Read |
| --- | --- |
| Understand services, hooks, threading or persistence | [Overview](00-overview.md), `docs/architecture.md` |
| Add or modify a gameplay module | [Module pattern](module-pattern.md), [Scope map](scope-map.md), `docs/modules.md` |
| Change camera aim, server rotations, movement correction or interactions | [Rotations](rotations.md), [Scope map](scope-map.md) |
| Work across modules, settings or ownership services | [Consistency](consistency.md), [Scope map](scope-map.md) |
| Build, test, launch or debug | [Agent guide](agent-guide.md), `docs/development.md` |
| Change terrain, entities, fonts or block-entity rendering | `docs/argentum.md`, [Agent guide](agent-guide.md) |
| Change accounts, tokens or sessions | `docs/accounts.md` |
| Change design, model, animation, font or sound assets | `docs/assets.md` |

## Documentation contract

Keep these pages focused on durable rules and navigation. Put detailed feature
contracts in `docs/`, close to the relevant engineering domain. Do not add session
summaries, timestamps, test-count claims, implementation diaries or old upstream
plans here. Update the corresponding source-linked documentation in the same change
that alters a contract.

When a change moves an entry point, changes ownership or adds a recurring task area,
update the request map in the same change. Keep entries as starting points, not an
inventory of every class or a record of completed work.

Paths in this handbook are repository-relative unless they start with `src/` or are
explicitly described otherwise. Never restore deleted V1 files merely because an old
document mentions them.
