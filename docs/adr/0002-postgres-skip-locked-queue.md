# ADR 0002 – Call queue on PostgreSQL `SKIP LOCKED`

**Status:** accepted

## Context
Several reps work the same campaign at the same time. Each must get a different lead, a lead
must not get stuck if a browser closes, and callbacks must return to the rep who promised them.
Redis or a message broker would add infrastructure that the initial scope explicitly avoids.

## Decision
Keep one `call_queue_items` row per campaign and lead. Claim it atomically with
`UPDATE … WHERE id = (SELECT … FOR UPDATE SKIP LOCKED LIMIT 1) RETURNING`. A claim carries a
time-limited lock (`locked_by`, `locked_until`), so an expired lock is reclaimable without
any background job.

## Consequences
* No extra infrastructure, and the claim is transactional with the rest of the data.
* Ordering rules (callbacks, priority, due time, retry delay) are plain SQL.
* Indexed on `(campaign_id, status, next_attempt_at)`. The query stays cheap well past the
  expected queue sizes (tens of thousands of leads per campaign).
