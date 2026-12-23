package com.csagent.config;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class ChatModelLoggingConfiguration {

    @org.springframework.context.annotation.Bean
    static BeanPostProcessor loggingChatModelWrapper(Environment environment) {
        ChatBackendResolver.ChatBackend backend = ChatBackendResolver.resolveChat(environment);
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (bean instanceof ChatModel chatModel && !(bean instanceof LoggingChatModel)) {
                    return new LoggingChatModel(chatModel, backend, beanName);
                }
                return bean;
            }
        };
    }
}