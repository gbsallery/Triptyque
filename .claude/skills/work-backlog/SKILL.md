---
name: work-backlog
description: Pick up the next Triptyque YouTrack card from the TRI Backlog, in the order shown on the TRI Kanban board, and either complete it (Develop → Review, committed and pushed to main) or, if it is too vague, post clarifying questions on the card. Use when idle, when asked to "work the backlog", "pick up the next card", or as the body of a /loop.
---

# Work the TRI backlog

Run this whenever there is nothing else in progress. One invocation handles cards one at a time until
the Backlog has nothing workable, then stops and reports.

**Re-query after every card.** New cards are often added while one is being worked, and priorities can
change. After finishing (or questioning, or getting blocked on) a card, go straight back to step 1 and
search again: never work from a list fetched before the last card, and never wait before re-checking.

## 1. Find candidate cards

Work cards **in the order they are shown, top to bottom, in the Backlog column of the TRI Kanban board**
(https://burp.myjetbrains.com/youtrack/projects/TRI/agiles/). The user arranges that column by hand, so
its order is the priority: it overrides the Priority field and creation dates.

1. List the Backlog (`mcp__youtrack__search_issues`, return fields `Priority`, `Stage`, `Assignee`;
   page through if `hasNextPage` is true):

   ```
   project: TRI Stage: Backlog
   ```

2. Get the board's card order. The YouTrack MCP search can't sort by board position, so read it
   from YouTrack's REST API (see **Board order** below): the board's Backlog column, cards top to bottom.
   Order the Backlog by that. Cards that are in the Backlog but not on the board go last, by the
   fallback order.

3. **Fallback**, only when the board order can't be read: highest priority first
   (**Show-stopper → Critical → Major → Normal → Minor**), ties by oldest `createdAt`. Say in the
   end-of-pass report that the board order wasn't available and why.

If nothing is in Backlog, say so in one line and stop.

## 2. Skip cards already waiting on an answer

For each card in order, read it with `get_issue` (`recentCommentsCount: 10`). If its most recent
comment starts with `**Questions from Claude**`, it is waiting for the user's answer: skip it.
A newer comment (the answer) after that marker means it is workable again.

## 3. Decide: workable or too vague?

Workable means you can state what "done" looks like and verify it (tests, build, a run of the app,
or a written artefact for a spike) without guessing at decisions that belong to the user.
Read `CLAUDE.md`, `README.md`, linked cards and any references the card gives before deciding;
don't ask what the code or docs already answer.

**Too vague** → add one comment (`add_issue_comment`) that starts with the exact marker line,
leave the Stage at Backlog, and move on to the next card:

```
**Questions from Claude**

Before I can pick this up I need:
1. <specific question, with the options you see and your recommendation where you have one>
2. ...
```

Keep it to the questions that block the work: a short list of specific questions.

## 4. Work the card

1. Set `Stage` to **Develop** (`update_issue`, `customFields: {"Stage": "Develop"}`) before touching code.
2. Do the work following `CLAUDE.md`: Kotlin under `uk.co.sallery.triptyque`, routes under `/api`,
   versions in `gradle/libs.versions.toml`. Never create `.vscode/`; delete it if a tool generates one.
3. Run every check before committing:
   `./gradlew :server:test` and `cd frontend && npm run lint && npm run check && npm test`
   (plus `npm run build` when the frontend changed). Fix failures; don't commit red.
4. Commit to `main` in small commits whose subject starts with the card id (`TRI-n: ...`), then
   `git push origin main` (trunk-based development).
5. Comment on the card: what changed, the commit hash(es), how it was verified, and anything left
   open or needing the user's decision.
6. Set `Stage` to **Review**. Never move a card past Review.

If you get stuck partway (blocked on a credential, a device, or a decision), leave the card in
**Develop**, comment with what is done and exactly what is blocking, and continue with the next card.

Some cards need things only the user can supply: Meural account credentials, real devices on the
network, sudo. Those count as blocking questions, not reasons to invent values.

## 5. Next card, or finish

Go back to step 1 immediately and search again. Only when a fresh search finds nothing workable
(empty Backlog, or every card is waiting on an answer) report briefly: cards completed (→ Review),
cards given questions, cards blocked in Develop. Then stop.

## Running it when idle

A skill can't wake itself. To keep it running in an open session, use `/loop /work-backlog`
(self-paced). A pass only ends once a fresh search finds nothing workable, so the loop's wait applies
only to an idle backlog: then choose a long wait (20–30 minutes) before the next check. Also run a
pass straight away, without waiting for the loop, whenever other work (such as a card the user asked
for directly) finishes.

## Board order

The board lives at https://burp.myjetbrains.com/youtrack/projects/TRI/agiles/. Its manual card order
comes from the REST API (`/youtrack/api/agiles` to find the TRI board and its current sprint, then that
sprint's board: the Backlog column's cards, in order). Reading it needs YouTrack API access from this
machine; until that is set up, use the fallback order in step 1.

