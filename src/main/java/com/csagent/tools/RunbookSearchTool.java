package com.csagent.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import com.csagent.config.ChatProviderConditions.OnRagEnabled;
import com.csagent.rag.RunbookSearchService;

@Component
@OnRagEnabled
public class RunbookSearchTool {

    private static final Logger log = LoggerFactory.getLogger(RunbookSearchTool.class);

    private final RunbookSearchService runbookSearchService;

    public RunbookSearchTool(RunbookSearchService runbookSearchService) {
        this.runbookSearchService = runbookSearchService;
    }

    @Tool(
            name = "spring_search_runbooks",
            description = "Spring AI @Tool (not MCP). Search indexed runbooks in pgvector — required before factual/how-to answers. "
                    + "Do not answer support questions from memory without calling this first. "
                    + "Returns [source=...] blocks; cite them. Empty hits = no indexed context.")
    public String searchRunbooks(
            @ToolParam(description = "Natural language search query") String query,
            @ToolParam(description = "Optional domain filter: game, payments, or general", required = false) String domain) {
        log.info("Runbook search step: spring_search_runbooks query={}, domain={}", query, domain);
        return runbookSearchService.search(query, domain);
    }
}