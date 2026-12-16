package com.arpit.schoolsync.tenant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.arpit.schoolsync.tenant.TenantAccess.Outcome;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TenantAccessTest {

    private final TenantAccess access = new TenantAccess(
            Map.of("gv_key", "green_valley", "sr_key", "sunrise"));

    @Test
    void ownKeyOnOwnPathIsAllowed() {
        TenantAccess.Decision d = access.decide("/v1/tenants/green_valley/datasets/students/rows", "gv_key");
        assertEquals(Outcome.OK, d.outcome());
        assertEquals("green_valley", d.tenant());
    }

    @Test
    void missingOrUnknownKeyIs401() {
        assertEquals(Outcome.UNAUTHORIZED, access.decide("/v1/tenants/green_valley/jobs/1", null).outcome());
        assertEquals(Outcome.UNAUTHORIZED, access.decide("/v1/tenants/green_valley/jobs/1", "").outcome());
        assertEquals(Outcome.UNAUTHORIZED, access.decide("/v1/tenants/green_valley/jobs/1", "nope").outcome());
    }

    @Test
    void anotherTenantsKeyIs404NeverForbidden() {
        TenantAccess.Decision d = access.decide("/v1/tenants/green_valley/datasets/students/rows", "sr_key");
        assertEquals(Outcome.NOT_FOUND, d.outcome());
        assertNull(d.tenant());
    }

    @Test
    void validKeyOnUnknownTenantIs404() {
        assertEquals(Outcome.NOT_FOUND, access.decide("/v1/tenants/other/jobs/1", "gv_key").outcome());
        assertEquals(Outcome.NOT_FOUND, access.decide("/v1/tenants/", "gv_key").outcome());
    }

    @Test
    void tenantPrefixMustMatchExactly() {
        assertEquals(Outcome.NOT_FOUND, access.decide("/v1/tenants/green_valley_x/jobs/1", "gv_key").outcome());
    }

    @Test
    void pathParsing() {
        assertTrue(TenantAccess.isTenantPath("/v1/tenants/sunrise"));
        assertFalse(TenantAccess.isTenantPath("/v1/other"));
        assertEquals("sunrise", TenantAccess.pathTenant("/v1/tenants/sunrise"));
        assertEquals("sunrise", TenantAccess.pathTenant("/v1/tenants/sunrise/jobs/9"));
        assertNull(TenantAccess.pathTenant("/health"));
    }

    @Test
    void pathsThatCouldBeRoutedToAnotherTenantAreRefused() {
        for (String p : new String[] {
                "/v1/tenants/sunrise/../green_valley/jobs/1",
                "/v1/tenants/sunrise/%2e%2e/green_valley/jobs/1",
                "/v1/tenants//green_valley/jobs/1",
                "/v1/tenants/sunrise/./jobs/1",
                "/v1/tenants/sunrise;x=/../green_valley/jobs/1",
                "/v1/tenants/sunrise\\..\\green_valley/jobs/1"}) {
            assertEquals(Outcome.NOT_FOUND, access.decide(p, "sr_key").outcome(), p);
        }
    }

    @Test
    void normalPathsStillWork() {
        assertEquals(Outcome.OK, access.decide("/v1/tenants/sunrise/datasets/exam_marks/rows", "sr_key").outcome());
        assertEquals(Outcome.OK, access.decide("/v1/tenants/sunrise/jobs/abc-123", "sr_key").outcome());
    }
}
