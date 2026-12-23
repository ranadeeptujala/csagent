package com.csagent.rag;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.csagent.agent.AgentGuardrails;
import com.csagent.config.ChatProviderConditions.OnRagEnabled;

@Configuration
@OnRagEnabled
public class RagConfig {

    @Bean("ragChatClient")
    ChatClient ragChatClient(ChatModel chatModel, VectorStore vectorStore) {
        var qaAdvisor = QuestionAnswerAdvisor.builder(vectorStore)
                .searchRequest(SearchRequest.builder().topK(6).similarityThreshold(0.55).build())
                .build();
        return ChatClient.builder(chatModel)
                .defaultSystem(AgentGuardrails.RAG_SYSTEM)
                .defaultAdvisors(qaAdvisor)
                .build();
    }
}