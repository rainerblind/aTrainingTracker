# Weekly Read-Only Reddit Community & Product-Idea Scan Archive

* **Requirement / Ticket**: `REQ-PRO-145` / `ATT-10061`, `ATT-10089`, `ATT-10109` (Parent Epic `ATT-2273`)
* **Scheduler**: `python3 tools/jira_util.py ensure-weekly-reviews` (`ensure_weekly_reddit_scan_ticket()`, `>= 5` days cadence)
* **Naming Convention**: `weekly_reddit_YYYY-KWnn.md` (including a `| **Date** | YYYY-MM-DD |` metadata header row)
* **Hard Non-Goals**:
  * **Strictly Read-Only**: Agents MUST NEVER post, comment, upvote/downvote, log in, or use Reddit OAuth/bot credentials. All Reddit posting remains 100% manual by the human Product Owner.
  * **No Unapproved Ticket Creation**: Feature/UX hypotheses in Section B are strictly proposals; never auto-create backlog tickets without PO approval.
* **Default Target Subreddits**: `r/cycling`, `r/bicycling`, `r/velo`, `r/running`, `r/triathlon`, `r/strava`, `r/garmin`, `r/Polarfitness`, `r/polar`, `r/AndroidApps`, `r/fossdroid` (overridable via `ATT_WEEKLY_REDDIT_SUBREDDITS` or `subreddits=` parameter).
* **Canonical Report & Jira Summary Comment Structure (`ATT-10109`)**:
  * **Section A — Helpful-Reply / Promotion Opportunities (5–8 threads)**: Active `< 7 days` threads (plus fully implemented capabilities moved from Section B). Every entry in **both** `weekly_reddit_YYYY-KWnn.md` and the Jira summary comment MUST include:
    1. `Subreddit + Title + Date + Direct URL` (plus age & engagement)
    2. `Reddit Discussion / Topic` (concise user problem & top-comment context)
    3. `App Solution / Highlight` (verified existing `aTrainingTracker` classes/features in `app/src/main/` and fit rationale)
    4. `Draft Reply` (transparent, non-spammy draft reply for manual PO review/posting)
  * **Section B — Feature / UX Ideas & Competitor Gaps (5–7 threads/themes)**: Up to `14 days` lookback capturing recurring sensor/app frustrations and concrete product hypotheses, deduplicated against prior `weekly_reddit_*.md` reports. Every entry in **both** `weekly_reddit_YYYY-KWnn.md` and the Jira summary comment MUST include:
    1. `Source(s)`: `Subreddit + Title + Date + Direct URL` for every cited thread
    2. **Codebase-First Gap Check (`app/src/main/`)**: Grep/inspect `app/src/main/` *before* listing an item in Section B:
       * If **fully implemented** in `app/src/main/`, move it to **Section A** as a promotion opportunity instead of pitching it as a gap in Section B.
       * If **partially implemented**, keep it in Section B only if a real gap remains and explicitly split `What Already Exists` vs. `What's Missing`.
* **Pre-Submission Review Checklist (Before Advancing to `Final Review (Human)`)**:
  * [ ] Strictly read-only execution confirmed (no login, OAuth, vote, or comment actions; no auto-created backlog tickets).
  * [ ] All Section A & B threads deduplicated against prior `docs/engineering/community/weekly_reddit_*.md` reports.
  * [ ] Every Section A entry in **both** the markdown report and the Jira summary comment contains `Subreddit + Title + Date + Direct URL`, `Reddit Discussion / Topic`, `App Solution / Highlight`, and `Draft Reply`.
  * [ ] Every Section B entry in **both** the markdown report and the Jira summary comment contains `Source(s)` (`Subreddit + Title + Date + Direct URL`).
  * [ ] Codebase-First Gap Check performed against `app/src/main/`: zero already-implemented features pitched in Section B (moved to Section A), and all partially implemented items explicitly split `What Already Exists` vs. `What's Missing`.
