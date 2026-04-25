package com.sk.k8agent.config;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.List;

@Configuration
public class McpClientConfig {

    private static final Logger log = LoggerFactory.getLogger(McpClientConfig.class);

    @Bean(destroyMethod = "closeGracefully")
    public McpSyncClient mcpSyncClient() {
        var transport = HttpClientSseClientTransport.builder("http://localhost:8080")
                .sseEndpoint("/sse")
                .build();

        McpSyncClient client = McpClient.sync(transport)
                .requestTimeout(Duration.ofSeconds(30))
                .build();

        client.initialize();
        log.info("MCP client connected to http://localhost:8080/sse — {} tool(s) available",
                client.listTools().tools().size());
        return client;
    }

    @Bean
    public ToolCallbackProvider mcpToolCallbackProvider(McpSyncClient mcpSyncClient) {
        return new SyncMcpToolCallbackProvider(List.of(mcpSyncClient));
    }
}
