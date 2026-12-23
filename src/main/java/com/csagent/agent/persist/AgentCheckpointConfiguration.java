package com.csagent.agent.persist;

import org.bsc.langgraph4j.checkpoint.BaseCheckpointSaver;
import org.bsc.langgraph4j.checkpoint.MemorySaver;
import org.bsc.langgraph4j.spring.ai.agentexecutor.AgentExecutorEx;
import org.bsc.langgraph4j.spring.ai.serializer.std.SpringAIStateSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
public class AgentCheckpointConfiguration {

    @Bean
    @ConditionalOnProperty(name = "app.agent.checkpoint.store", havingValue = "postgres")
    BaseCheckpointSaver postgresAgentCheckpointSaver(@Qualifier("playerBalanceJdbc") JdbcTemplate jdbc) {
        var stateSerializer = new SpringAIStateSerializer<>(AgentExecutorEx.State::new);
        return new PostgresCheckpointSaver(jdbc, stateSerializer);
    }

    @Bean
    @ConditionalOnProperty(name = "app.agent.checkpoint.store", havingValue = "memory")
    BaseCheckpointSaver memoryAgentCheckpointSaver() {
        return new MemorySaver();
    }
}