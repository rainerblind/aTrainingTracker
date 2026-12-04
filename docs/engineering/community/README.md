# Weekly Read-Only Reddit Community & Product-Idea Scan Archive

* **Requirement / Ticket**: `REQ-PRO-145` / `ATT-10061` (Parent Epic `ATT-2273`)
* **Scheduler**: `python3 tools/jira_util.py ensure-weekly-reviews` (`ensure_weekly_reddit_scan_ticket()`, `>= 6` days cadence)
* **Naming Convention**: `weekly_reddit_YYYY-KWnn.md` (including a `| **Date** | YYYY-MM-DD |` metadata header row)
* **Hard Non-Goals**:
  * **Strictly Read-Only**: Agents MUST NEVER post, comment, upvote/downvote, log in, or use Reddit OAuth/bot credentials. All Reddit posting remains 100% manual by the human Product Owner.
  * **No Unapproved Ticket Creation**: Feature/UX hypotheses in Section B are strictly proposals; never auto-create backlog tickets without PO approval.
* **Default Target Subreddits**: `r/cycling`, `r/bicycling`, `r/velo`, `r/running`, `r/triathlon`, `r/strava`, `r/garmin`, `r/Polarfitness`, `r/polar`, `r/AndroidApps`, `r/fossdroid` (overridable via `ATT_WEEKLY_REDDIT_SUBREDDITS` or `subreddits=` parameter).
* **Report Structure**:
  * **Section A — Helpful-Reply / Promotion Opportunities (5–8 threads)**: Active `< 7 days` threads with direct URL, engagement, user problem, fit rationale, and transparent non-spammy draft reply for manual PO review.
  * **Section B — Feature / UX Ideas & Competitor Gaps (5–7 threads/themes)**: Up to `14 days` lookback capturing recurring sensor/app frustrations and concrete product hypotheses, deduplicated against prior `weekly_reddit_*.md` reports.
