package com.vitaledge.config;

import java.sql.Statement;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Test-only Flyway callback (D-18): the shared migrations are written for PostgreSQL and
 * use {@code timestamptz}, which H2 does not provide as a built-in type. Before the first
 * migration runs on H2 this callback creates it as a domain so V1…Vn stay byte-identical
 * for both databases. On PostgreSQL {@code timestamptz} is native, the guard below
 * short-circuits and nothing happens.
 *
 * <p>{@code jsonb} is deliberately NOT shimmed. A TEXT-backed {@code jsonb} domain makes
 * JSON round-trip perfectly (probe-verified), but it can only be created on a database
 * with no tables yet — in the real Flyway flow {@code flyway_schema_history} exists before
 * this callback runs and H2 2.4.240 then rejects creation with
 * {@code Domain "JSONB (PUBLIC.flyway_schema_history)" already exists [90119-240]}, even
 * though information_schema.domains is empty and {@code DROP DOMAIN IF EXISTS jsonb} is a
 * no-op (probe-verified — the name is taken by H2's built-in type alias). JSON columns
 * therefore keep H2's native jsonb, and the read-side double-encoding is handled by the
 * test-only JSON FormatMapper instead.</p>
 *
 * <p>Registered only via {@link H2FlywayTestConfig} ({@code FlywayConfigurationCustomizer}),
 * because Spring Boot 4 removed the {@code spring.flyway.callbacks} property and
 * {@code spring.flyway.init-sql} is silently ignored when Flyway gets an external
 * {@code DataSource}.</p>
 */
public class H2TypeShimsCallback implements Callback {

    private static final Logger log = LoggerFactory.getLogger(H2TypeShimsCallback.class);

    @Override
    public String getCallbackName() {
        return "h2TypeShims";
    }

    @Override
    public boolean supports(Event event, Context context) {
        return event == Event.BEFORE_MIGRATE;
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return false;
    }

    @Override
    public void handle(Event event, Context context) {
        if (!isH2(context)) {
            return;
        }
        try (Statement statement = context.getConnection().createStatement()) {
            // Flyway owns the Connection returned by context.getConnection(); do not close it.
            createDomainIfMissing(statement, "timestamptz", "TIMESTAMP WITH TIME ZONE");
            log.debug("Prepared H2 timestamptz domain for the shared migrations");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to create H2 type shims before migration", e);
        }
    }

    private static void createDomainIfMissing(Statement statement, String name, String type)
            throws Exception {
        if (findDomainBaseType(statement, name) == null) {
            statement.execute("CREATE DOMAIN " + name + " AS " + type);
        }
    }

    /**
     * Case-insensitive lookup of a domain's base type in information_schema.domains;
     * returns {@code null} when the domain does not exist.
     */
    private static String findDomainBaseType(Statement statement, String name) throws Exception {
        try (java.sql.ResultSet rs = statement.executeQuery(
                "SELECT data_type FROM information_schema.domains WHERE UPPER(domain_name) = '"
                        + name.toUpperCase() + "'")) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    private static boolean isTextLike(String dataType) {
        String upper = dataType.toUpperCase();
        return upper.contains("CHARACTER VARYING") || upper.contains("VARCHAR") || upper.equals("TEXT");
    }

    private static boolean isH2(Context context) {
        try {
            String product = context.getConnection().getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase().contains("h2");
        } catch (Exception e) {
            return false;
        }
    }
}
