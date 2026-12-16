package com.arpit.schoolsync.tenant;

import java.util.Map;

/**
 * The single rule for who may see which tenant's data. Pure: no HTTP, no database.
 * A missing or unknown key is 401. A key used on another tenant's path is 404, never 403,
 * so a caller cannot even learn that the other tenant exists.
 */
public final class TenantAccess {

    public enum Outcome { OK, UNAUTHORIZED, NOT_FOUND }

    public record Decision(Outcome outcome, String tenant) {}

    private static final String PREFIX = "/v1/tenants/";

    private final Map<String, String> tenantByKey;

    public TenantAccess(Map<String, String> tenantByKey) {
        this.tenantByKey = Map.copyOf(tenantByKey);
    }

    /** True for paths that carry a tenant and must be protected. */
    public static boolean isTenantPath(String path) {
        return path != null && path.startsWith(PREFIX);
    }

    /** The tenant segment of a tenant path, or null. */
    public static String pathTenant(String path) {
        if (!isTenantPath(path)) {
            return null;
        }
        String rest = path.substring(PREFIX.length());
        int slash = rest.indexOf('/');
        String t = slash < 0 ? rest : rest.substring(0, slash);
        return t.isEmpty() ? null : t;
    }

    /**
     * A path whose tenant segment the router could read differently from us is refused outright:
     * empty, "." or ".." segments, path parameters (;), encoded characters (%) and backslashes.
     * Without this, /v1/tenants/sunrise/../green_valley/... could be authorised as sunrise but routed as green_valley.
     */
    static boolean isCleanPath(String path) {
        if (path == null || path.indexOf(';') >= 0 || path.indexOf('%') >= 0 || path.indexOf('\\') >= 0) {
            return false;
        }
        String[] segments = path.substring(1).split("/", -1);
        for (int i = 0; i < segments.length; i++) {
            String s = segments[i];
            boolean last = i == segments.length - 1;
            if (s.equals(".") || s.equals("..") || (s.isEmpty() && !last)) {
                return false;
            }
        }
        return true;
    }

    public Decision decide(String path, String apiKey) {
        String keyTenant = apiKey == null ? null : tenantByKey.get(apiKey.trim());
        if (keyTenant == null) {
            return new Decision(Outcome.UNAUTHORIZED, null);
        }
        if (!isCleanPath(path) || !keyTenant.equals(pathTenant(path))) {
            return new Decision(Outcome.NOT_FOUND, null);
        }
        return new Decision(Outcome.OK, keyTenant);
    }
}
