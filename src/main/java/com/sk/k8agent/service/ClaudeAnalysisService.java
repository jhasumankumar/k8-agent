package com.sk.k8agent.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.stereotype.Service;

@Service
public class ClaudeAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(ClaudeAnalysisService.class);

    private final ChatClient chatClient;

    public ClaudeAnalysisService(ChatModel chatModel,
                                  ToolCallbackProvider mcpToolCallbackProvider) {
        this.chatClient = ChatClient.builder(chatModel)
                .defaultTools(mcpToolCallbackProvider.getToolCallbacks())
                .build();
    }

    public String analyzeRestartLoop(String namespace, String podName, String containerName,
                                     int restartCount, String exitReason, Integer exitCode) {
        String prompt = """
                A Kubernetes container is stuck in a restart loop. Use any available tools to \
                investigate, then provide a concise diagnosis and recommended remediation step.

                Namespace: %s
                Pod: %s
                Container: %s
                Restart count: %d
                Last exit reason: %s
                Last exit code: %d
                """.formatted(namespace, podName, containerName, restartCount,
                exitReason != null ? exitReason : "unknown",
                exitCode != null ? exitCode : -1);

        log.info("ClaudeAnalysisService: starting agentic analysis for {}/{}", namespace, podName);

        String analysis = chatClient.prompt()
                .user(prompt)
                .call()
                .content();

        log.info("ClaudeAnalysisService: analysis complete for {}/{}", namespace, podName);
        return analysis;
    }
}
