package com.hmdp.ai.memory;

import com.hmdp.ai.dto.ConversationSummaryDTO;
import com.hmdp.ai.dto.MessageDTO;
import com.hmdp.ai.entity.AiConversation;
import org.springframework.ai.chat.messages.Message;

import java.util.List;

public interface ConversationMemoryService {

    AiConversation getOrCreateConversation(Long userId, Long conversationId, String prompt, String scene);

    void updateConversation(Long conversationId, String scene, String latestPrompt);

    void appendUserMessage(Long conversationId, String content);

    void appendAssistantMessage(Long conversationId, String content);

    void appendToolMessage(Long conversationId, String toolName, Object payload);

    List<Message> loadRecentMessages(Long conversationId, int windowSize);

    List<ConversationSummaryDTO> listConversations(Long userId);

    List<MessageDTO> listMessages(Long userId, Long conversationId);
}
