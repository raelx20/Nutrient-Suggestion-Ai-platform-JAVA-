-- Expand medical condition / chronic disease choices and add a free-text
-- "other" option so users can specify conditions not listed.

UPDATE questions
SET options = '["diabetes","hypertension","heart_disease","high_cholesterol","thyroid","pcos","kidney_disease","liver_disease","other","none"]'::jsonb,
    updated_at = now()
WHERE question_key = 'medical_conditions';

UPDATE questions
SET options = '["diabetes","hypertension","heart_disease","high_cholesterol","asthma","thyroid","pcos","kidney_disease","other","none"]'::jsonb,
    updated_at = now()
WHERE question_key = 'chronic_diseases';
