package com.arpit.schoolsync.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class DatabaseUrlTest {

    @Test
    void convertsPostgresUrlWithCredentials() {
        DatabaseUrl u = DatabaseUrl.parse("postgresql://schoolsync:secret@localhost:5432/schoolsync");
        assertEquals("jdbc:postgresql://localhost:5432/schoolsync", u.jdbcUrl());
        assertEquals("schoolsync", u.username());
        assertEquals("secret", u.password());
    }

    @Test
    void defaultsThePortAndKeepsQueryOptions() {
        DatabaseUrl u = DatabaseUrl.parse("postgres://app:pw@db.internal/prod?sslmode=require");
        assertEquals("jdbc:postgresql://db.internal:5432/prod?sslmode=require", u.jdbcUrl());
    }

    @Test
    void decodesPercentEncodedPasswords() {
        DatabaseUrl u = DatabaseUrl.parse("postgresql://app:p%40ss%2Bw@localhost/db");
        assertEquals("p@ss+w", u.password());
    }

    @Test
    void worksWithoutCredentials() {
        DatabaseUrl u = DatabaseUrl.parse("postgresql://localhost:5432/db");
        assertNull(u.username());
        assertNull(u.password());
    }

    @Test
    void passesJdbcUrlsThrough() {
        assertEquals("jdbc:postgresql://h/db", DatabaseUrl.parse("jdbc:postgresql://h/db").jdbcUrl());
    }

    @Test
    void rejectsBadInput() {
        assertThrows(IllegalArgumentException.class, () -> DatabaseUrl.parse(null));
        assertThrows(IllegalArgumentException.class, () -> DatabaseUrl.parse("  "));
        assertThrows(IllegalArgumentException.class, () -> DatabaseUrl.parse("mysql://u:p@h/db"));
        assertThrows(IllegalArgumentException.class, () -> DatabaseUrl.parse("postgresql://u:p@h:5432/"));
    }
}
