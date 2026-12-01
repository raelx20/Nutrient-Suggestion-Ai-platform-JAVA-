-- VitalEdge V6 (D-37): stop product deletion from silently destroying recommendation
-- history.
--
-- V1 declared recommendations.product_id with ON DELETE CASCADE, so deleting one product
-- wiped every user's recommendation rows for it (and, through the score-history FK
-- cascade, their scoring detail). History must survive product retirement: the FK becomes
-- ON DELETE RESTRICT and ProductService.delete refuses with HTTP 409 when history exists
-- (the RESTRICT action is the database-level backstop if a code path ever bypasses the
-- service guard).
--
-- The drop is placeholder-driven for the same reason as V4: V1's inline REFERENCES was
-- auto-named per database - PostgreSQL deterministic
-- (recommendations_product_id_fkey, confirmed on the live volume) and H2 deterministic
-- from its internal object counter (CONSTRAINT_D5EF5, probe-verified by running the real
-- V1..V3 sequence on H2 2.4.240). Placeholder values live in application.yml (PG) and
-- src/test/resources/application-test.yml (H2).

${drop_reco_product_fk}
ALTER TABLE recommendations ADD CONSTRAINT fk_reco_product
    FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE RESTRICT;
