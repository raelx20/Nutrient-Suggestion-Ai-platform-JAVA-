-- VitalEdge V12 (D-23): phone contact column on counsellors.
--
-- The counsellor escalation card (CounsellorCard) can now display a phone number
-- alongside name/email/specialty/qualification, closing the "no name/phone/email"
-- gap in D-23. Nullable so existing counsellor rows remain valid.
ALTER TABLE counsellors ADD COLUMN phone varchar(50);
