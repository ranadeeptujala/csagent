package com.csagent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import reactor.core.publisher.Flux;

/**
 * Logs active chat route/model on every agent/RAG LLM call.
 */
public class LoggingChatModel implements ChatModel {

    private static final Logger log = LoggerFactory.getLogger(LoggingChatModel.class);

    private final ChatModel delegate;
    private final ChatBackendResolver.ChatBackend backend;
    private final String beanName;

    LoggingChatModel(ChatModel delegate, ChatBackendResolver.ChatBackend backend, String beanName) {
        this.delegate = delegate;
        this.backend = backend;
        this.beanName = beanName;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        logCall(prompt, "call");
        return delegate.call(prompt);
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        logCall(prompt, "stream");
        return delegate.stream(prompt);
    }

    @Override
    public ChatOptions getDefaultOptions() {
        return delegate.getDefaultOptions();
    }

    private void logCall(Prompt prompt, String mode) {
        int n = prompt.getInstructions() != null ? prompt.getInstructions().size() : 0;
        String optionsModel = null;
        ChatOptions opts = prompt.getOptions();
        if (opts != null && opts.getModel() != null) {
            optionsModel = opts.getModel();
        }
        log.info(
                "{} bean={} — {}",
                mode,
                beanName,
                ChatBackendResolver.formatChatCall(backend, n, optionsModel));
    }

    ChatModel unwrap() {
        return delegate;
    }
}