# Analytics – KPI definitions

All reports are scoped to one workspace. Day, week and month boundaries use the
**workspace time zone** (`workspaces.timezone`); weeks start on Monday. Members without the
`VIEW_TEAM_STATS` permission (sales reps) only see their own numbers.

| Term | Definition |
|---|---|
| **Attempt / call** | One row in `calls` that has an outcome. Each dial counts, including retries of the same lead. |
| **Contact** | An attempt whose outcome has `reached_contact = true` (someone answered and a conversation happened). |
| **Positive** | An attempt whose outcome has `positive = true` (interested, proposal requested, deal won, …). |
| **Unique leads** | Distinct `lead_id` among the attempts in the period. |
| **Contact rate** | contacts ÷ attempts |
| **Positive rate** | positive ÷ attempts |
| **Lead conversion** | positive ÷ unique leads |
| **Calls per hour** | attempts ÷ active session hours. A session's length runs from `started_at` to `ended_at`, or to its last call if it was never ended. Sessions shorter than one minute are ignored. |
| **Talk time** | Sum of `calls.duration_seconds` (time between dialing and saving the outcome, as measured by the client). |
| **Won value** | Count of `WON` outcomes × the campaign's `offer_value`. This is an estimate until the Proposals/Pipeline modules record real deal values. |
| **Heatmap cell** | Attempts and contacts grouped by ISO weekday (1 = Monday) and hour in the workspace time zone. |
| **Change vs. previous period** | (current − previous) ÷ previous. Shown as "–" when the previous period is 0. |

Outcome flags are configurable per workspace (Settings → Call outcomes), so changing them
changes the KPIs retroactively. This is intentional: the flags define what the team considers a
contact or a success.
