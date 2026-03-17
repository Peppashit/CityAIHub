package com.hmdp.ai.agent.loop;

import com.hmdp.ai.dto.AgentRecommendResponse;
import lombok.Data;

@Data
public class AgentLoopResult {

    private String scene;

    private AgentRecommendResponse recommendation;

    private PreparedShopInsight shopInsight;

    private java.util.List<com.hmdp.ai.dto.KnowledgeHitDTO> knowledgeHits;

    private java.util.List<ToolExecutionLog> toolLogs;
}
