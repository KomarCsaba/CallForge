/**
 * Calling engine: per-campaign call queues, concurrency-safe lead claiming
 * ({@code SELECT ... FOR UPDATE SKIP LOCKED}), call sessions, call logging, customizable call
 * outcomes and retry rules. Publishes {@link com.callforge.calling.CallCompleted}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Calling")
package com.callforge.calling;
