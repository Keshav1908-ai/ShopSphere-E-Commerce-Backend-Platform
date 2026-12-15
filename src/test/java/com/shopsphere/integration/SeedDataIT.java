package com.shopsphere.integration;

import com.shopsphere.support.EmbeddedInfrastructure;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies the dev-profile migrations (schema + sample catalogue) to a fresh database, proving
 * that the seed script used for local development and load testing is valid.
 */
class SeedDataIT {

    @Test
    void devSeedMigrationsApplyCleanly() throws Exception {
        EmbeddedInfrastructure.start();
        String adminUrl = EmbeddedInfrastructure.jdbcUrl();
        try (Connection c = DriverManager.getConnection(adminUrl, "postgres", "postgres");
             Statement s = c.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS seedcheck");
            s.execute("CREATE DATABASE seedcheck");
        }
        String url = adminUrl.replaceFirst("/postgres(\\?|$)", "/seedcheck$1");

        var result = Flyway.configure()
                .dataSource(url, "postgres", "postgres")
                .locations("classpath:db/migration", "classpath:db/seed")
                .load()
                .migrate();
        assertThat(result.success).isTrue();

        try (Connection c = DriverManager.getConnection(url, "postgres", "postgres");
             Statement s = c.createStatement()) {
            assertThat(count(s, "select count(*) from categories")).isEqualTo(8);
            assertThat(count(s, "select count(*) from products")).isEqualTo(10_015);
            assertThat(count(s, "select count(*) from inventory_transactions where type = 'INITIAL_STOCK'")).isEqualTo(10_015);
            assertThat(count(s, "select count(*) from users")).as("no seeded accounts or passwords").isZero();
            assertThat(count(s, "select count(distinct category_id) from products")).isEqualTo(8);
        }
    }

    private static long count(Statement s, String sql) throws Exception {
        try (ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
