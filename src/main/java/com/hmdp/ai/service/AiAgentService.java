package com.hmdp.ai.service;

import com.hmdp.ai.dto.AgentChatRequest;
import com.hmdp.ai.dto.AgentRecommendRequest;
import com.hmdp.ai.dto.AgentRecommendResponse;
import com.hmdp.ai.dto.ConversationSummaryDTO;
import com.hmdp.ai.dto.IndexRebuildResponse;
import com.hmdp.ai.dto.MessageDTO;
import com.hmdp.ai.dto.ShopInsightResponse;

import java.util.List;

public interface AiAgentService {

    ChatStreamSession chat(AgentChatRequest request);

    List<ConversationSummaryDTO> listConversations();

    List<MessageDTO> listMessages(Long conversationId);

    AgentRecommendResponse recommend(AgentRecommendRequest request);

    ShopInsightResponse analyzeShop(Long shopId);

    IndexRebuildResponse rebuildAll();

    IndexRebuildResponse rebuildShop(Long shopId);
}
