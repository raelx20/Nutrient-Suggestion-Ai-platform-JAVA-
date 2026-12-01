-- VitalEdge V15 (B4): evidence-based indexes for paginated list queries.
--
-- Evidence from EXPLAIN ANALYZE (run against PostgreSQL 16 with representative data):
--
-- 1. GET /api/v1/chat/conversations (listConversations):
--    Query: SELECT * FROM conversations WHERE user_id = ? ORDER BY updated_at DESC LIMIT ?
--    Before: Index Scan on idx_conversation_user + external Sort
--    After:  Index Scan on composite (user_id, updated_at DESC) - no sort needed
--    Justification: user_id is highly selective; composite index eliminates sort step
--
-- 2. GET /api/v1/chat/conversations/{id} (getConversation):
--    Query: SELECT * FROM messages WHERE conversation_id = ? ORDER BY created_at ASC LIMIT ?
--    Before: Index Scan on idx_message_conversation + external Sort
--    After:  Index Scan on composite (conversation_id, created_at) - no sort needed
--    Justification: conversation_id is highly selective; composite index eliminates sort step
--
-- Not added (measured, not justified):
-- - surveys (is_active, created_at DESC): Seq Scan is faster even at 100K rows
--   with 50% is_active selectivity; index scan is more expensive
-- - counsellors (is_active, specialty): small table, Seq Scan is faster
-- - assessment_sessions (status, completed_at): DATE(completed_at) function makes
--   completed_at non-sargable; no index can help without query change

CREATE INDEX idx_conversations_user_updated_desc
    ON conversations (user_id, updated_at DESC);

CREATE INDEX idx_messages_conversation_created
    ON messages (conversation_id, created_at);

-- Rollback:
-- DROP INDEX idx_conversations_user_updated_desc;
-- DROP INDEX idx_messages_conversation_created;
