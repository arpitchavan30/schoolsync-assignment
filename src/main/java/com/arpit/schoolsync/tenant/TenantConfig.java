package com.arpit.schoolsync.tenant;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Loads the API-key to tenant map from a JSON file (seed/tenants.json by default). */
@Configuration
public class TenantConfig {

    @Bean
    public TenantAccess tenantAccess(JsonMapper mapper, @Value("${schoolsync.tenants-file}") String file) throws Exception {
        Map<String, String> keys = mapper.readValue(Files.readString(Path.of(file)), new TypeReference<>() {});
        return new TenantAccess(keys);
    }
}
