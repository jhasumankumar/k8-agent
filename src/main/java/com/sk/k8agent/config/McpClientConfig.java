package com.sk.k8agent.config;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class McpClientConfig {

    private static final Logger log = LoggerFactory.getLogger(McpClientConfig.class);

    @Bean(destroyMethod = "closeGracefully")
    public McpSyncClient mcpSyncClient(
            @Value("${k8agent.mcp.url}") String mcpUrl,
            @Value("${k8agent.mcp.sse-endpoint}") String sseEndpoint) {

        var transport = HttpClientSseClientTransport.builder(mcpUrl)
                .sseEndpoint(sseEndpoint)
                .build();

        McpSyncClient client = McpClient.sync(transport)
                .requestTimeout(Duration.ofSeconds(30))
                .build();

        try {
            client.initialize();
            log.info("MCP client connected to {}{} — {} tool(s) available",
                    mcpUrl, sseEndpoint, client.listTools().tools().size());
        } catch (Exception e) {
            log.warn("MCP client could not connect to {}{} — tools unavailable until server is reachable: {}",
                    mcpUrl, sseEndpoint, e.getMessage());
        }
        return client;
    }
}
