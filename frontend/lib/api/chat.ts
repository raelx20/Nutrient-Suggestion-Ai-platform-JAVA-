/* ================================================================
 * Chat API — typed wrappers for /api/v1/chat endpoints.
 * ================================================================ */

import { api } from "./client";
import type {
  ChatRequest,
  ChatResponse,
  ConversationResponse,
} from "@/types";
import type { Page } from "@/types/page";

const BASE = "/api/v1/chat";

export const chatApi = {
  /** Send a message (optionally within an existing conversation). */
  sendMessage(
    data: ChatRequest,
    conversationId?: string
  ): Promise<ChatResponse> {
    const url = conversationId
      ? `${BASE}?conversationId=${conversationId}`
      : BASE;
    return api.post(url, data);
  },

  /** List conversations for the current user (paginated). */
  listConversations(page = 0, size = 20): Promise<Page<ConversationResponse>> {
    return api.get(`${BASE}/conversations?page=${page}&size=${size}`);
  },

  /** Get a specific conversation with paginated messages. */
  getConversation(id: string, page = 0, size = 50): Promise<ConversationResponse> {
    return api.get(`${BASE}/conversations/${id}?page=${page}&size=${size}`);
  },
};
