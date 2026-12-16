package com.arpit.schoolsync.tenant;

/**
 * The tenant of the request being served. Set once by {@link TenantFilter}; data-access code reads it
 * from here instead of taking a tenant from the URL, so no query can forget to scope itself.
 * Background work (builds) carries the tenant explicitly and binds it with {@link #runAs}.
 */
public final class TenantContext {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private TenantContext() {}

    public static String require() {
        String t = CURRENT.get();
        if (t == null) {
            throw new IllegalStateException("no tenant bound to this thread");
        }
        return t;
    }

    public static void set(String tenant) {
        CURRENT.set(tenant);
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static void runAs(String tenant, Runnable work) {
        String previous = CURRENT.get();
        CURRENT.set(tenant);
        try {
            work.run();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}
