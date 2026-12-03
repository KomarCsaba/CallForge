package com.callforge.calling;

/** Number of queue items per state in one campaign; {@code dueNow} is the callable part of {@code pending}. */
public record QueueStats(long pending, long dueNow, long inProgress, long done, long exhausted, long removed) {
}
