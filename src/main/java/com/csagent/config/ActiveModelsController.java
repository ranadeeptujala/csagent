package com.csagent.config;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/models")
public class ActiveModelsController {

    private final ActiveChatBackendStartupLogger modelsLogger;

    public ActiveModelsController(ActiveChatBackendStartupLogger modelsLogger) {
        this.modelsLogger = modelsLogger;
    }

    @GetMapping("/active")
    public Map<String, Object> active() {
        return modelsLogger.activeModelsSnapshot();
    }
}