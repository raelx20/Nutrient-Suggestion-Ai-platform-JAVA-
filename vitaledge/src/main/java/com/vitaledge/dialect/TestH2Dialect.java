package com.vitaledge.dialect;

import java.sql.Types;
import org.hibernate.dialect.H2Dialect;
import org.hibernate.service.ServiceRegistry;
import org.hibernate.type.SqlTypes;
import org.hibernate.type.descriptor.sql.internal.DdlTypeImpl;
import org.hibernate.type.descriptor.sql.spi.DdlTypeRegistry;

/**
 * Test-only H2 dialect that maps JSON columns to plain text. H2's native {@code json}
 * type round-trips JSON as a double-encoded string through {@link java.sql.ResultSet},
 * which Hibernate's JSON format mapper cannot parse. Storing JSON as text keeps the
 * in-memory test database (and the JSON read/write path) compatible with production.
 */
public class TestH2Dialect extends H2Dialect {

    @Override
    protected String columnType(final int sqlTypeCode){
        if (sqlTypeCode == SqlTypes.JSON) {
            return "text";
        }
        return super.columnType(sqlTypeCode);
    }

    /**
     * D-18: schema validation compares the entity's expected JDBC type with the type the
     * database reports. The shared migrations create {@code timestamptz} columns while the
     * entities use {@link java.time.LocalDateTime} (Types#TIMESTAMP); H2 reports the domain
     * columns as {@code TIMESTAMP_WITH_TIMEZONE}, which the base dialect does not treat as
     * equivalent, so validation failed with "wrong column type ... created_at".
     *
     * <p>Production PostgreSQL accepts this same pairing (its validation pass was verified
     * live in M2), so the test dialect extends the equivalence here to accept exactly what
     * production accepts — nothing else.</p>
     */
    @Override
    public boolean equivalentTypes(final int typeCode1, final int typeCode2){
        if (super.equivalentTypes(typeCode1, typeCode2)) {
            return true;
        }
        return isTimestampFamily(typeCode1) && isTimestampFamily(typeCode2);
    }

    private static boolean isTimestampFamily(final int typeCode){
        return typeCode == Types.TIMESTAMP || isTimestampWithTimeZone(typeCode);
    }

    private static boolean isTimestampWithTimeZone(final int typeCode){
        return typeCode == Types.TIMESTAMP_WITH_TIMEZONE;
    }
}
