package com.arpit.schoolsync.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Builds the one DataSource from the DATABASE_URL environment variable. No secrets live in the repo. */
@Configuration
public class DataSourceConfig {

    @Bean
    public DataSource dataSource(Environment env) {
        DatabaseUrl url = DatabaseUrl.parse(env.getProperty("DATABASE_URL"));
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(url.jdbcUrl());
        cfg.setUsername(url.username());
        cfg.setPassword(url.password());
        cfg.setMaximumPoolSize(env.getProperty("DB_POOL_SIZE", Integer.class, 10));
        cfg.setPoolName("schoolsync");
        return new HikariDataSource(cfg);
    }
}
