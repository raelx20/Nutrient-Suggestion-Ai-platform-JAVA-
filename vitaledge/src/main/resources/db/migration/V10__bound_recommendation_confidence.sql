-- VitalEdge V10 (D-19): bound recommendation confidence to [0, 1].
--
-- M8 Patch 24 fixed the Java side so confidence = totalScore / MAX_TOTAL_SCORE
-- (theoretical max 140) and can never exceed 1. Legacy rows produced by the
-- pre-fix denominator of 100 can hold values up to 1.4, so they must be clamped
-- *before* the upper CHECK is added (both PostgreSQL and H2 validate CHECKs
-- against existing rows immediately).
UPDATE recommendations SET confidence = 1.0 WHERE confidence > 1.0;

ALTER TABLE recommendations ADD CONSTRAINT ck_reco_confidence_upper
    CHECK (confidence <= 1.0);
