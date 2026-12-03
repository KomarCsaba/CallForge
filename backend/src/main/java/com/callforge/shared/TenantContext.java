package com.callforge.shared;

import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * The workspace the current thread acts in, once membership has been verified. Database
 * connections handed out while it is set are restricted to that workspace by PostgreSQL
 * row-level security. Unset means system context (background jobs, sign-up, capability links).
 */
public final class TenantContext {

    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static @Nullable UUID current() {
        return CURRENT.get();
    }

    public static void set(UUID workspaceId) {
        CURRENT.set(workspaceId);
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** Runs {@code work} inside the given workspace and restores the previous context afterwards. */
    public static <T> T callAs(UUID workspaceId, Supplier<T> work) {
        UUID previous = CURRENT.get();
        CURRENT.set(workspaceId);
        try {
            return work.get();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }
}
