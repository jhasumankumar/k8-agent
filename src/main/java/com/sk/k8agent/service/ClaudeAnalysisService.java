package com.sk.k8agent.service;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.*;
import com.fasterxml.jackson.core.type.TypeReference;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class ClaudeAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(ClaudeAnalysisService.class);
    private static final int MAX_ITERATIONS = 10;

    private final AnthropicClient anthropicClient;
    private final McpSyncClient mcpSyncClient;

    public ClaudeAnalysisService(McpSyncClient mcpSyncClient) {
        this.anthropicClient = AnthropicOkHttpClient.fromEnv(); // reads ANTHROPIC_API_KEY
        this.mcpSyncClient = mcpSyncClient;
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

        List<Tool> mcpTools = buildAnthropicTools();

        List<MessageParam> messages = new ArrayList<>();
        messages.add(MessageParam.builder()
                .role(MessageParam.Role.USER)
                .content(prompt)
                .build());

        for (int i = 0; i < MAX_ITERATIONS; i++) {
            MessageCreateParams.Builder paramsBuilder = MessageCreateParams.builder()
                    .model(Model.CLAUDE_OPUS_4_6)
                    .maxTokens(1024L)
                    .messages(messages);
            mcpTools.forEach(paramsBuilder::addTool);

            Message response = anthropicClient.messages().create(paramsBuilder.build());
            boolean isToolUse = response.stopReason()
                    .filter(StopReason.TOOL_USE::equals)
                    .isPresent();

            if (!isToolUse) {
                String result = response.content().stream()
                        .filter(ContentBlock::isText)
                        .map(b -> b.asText().text())
                        .collect(Collectors.joining());
                log.info("ClaudeAnalysisService: analysis complete for {}/{}", namespace, podName);
                return result;
            }

            // Append assistant turn (text + tool_use blocks)
            messages.add(buildAssistantTurn(response.content()));

            // Execute each tool call via MCP and collect results
            List<ContentBlockParam> toolResults = new ArrayList<>();
            for (ContentBlock block : response.content()) {
                if (!block.isToolUse()) continue;
                ToolUseBlock tu = block.asToolUse();

                Map<String, Object> args = tu._input().convert(new TypeReference<>() {});
                log.info("ClaudeAnalysisService: calling MCP tool '{}' with args {}", tu.name(), args);

                McpSchema.CallToolResult mcpResult = mcpSyncClient.callTool(
                        new McpSchema.CallToolRequest(tu.name(), args));

                String resultText = mcpResult.content().stream()
                        .map(c -> c instanceof McpSchema.TextContent tc ? tc.text() : c.toString())
                        .collect(Collectors.joining("\n"));

                toolResults.add(ContentBlockParam.ofToolResult(
                        ToolResultBlockParam.builder()
                                .toolUseId(tu.id())
                                .content(resultText)
                                .build()));
            }

            // Append tool results as user turn
            messages.add(MessageParam.builder()
                    .role(MessageParam.Role.USER)
                    .contentOfBlockParams(toolResults)
                    .build());
        }

        log.warn("ClaudeAnalysisService: reached max iterations ({}) for {}/{}", MAX_ITERATIONS, namespace, podName);
        return "Analysis incomplete — max tool iterations reached.";
    }

    private List<Tool> buildAnthropicTools() {
        return mcpSyncClient.listTools().tools().stream()
                .map(mcpTool -> {
                    McpSchema.JsonSchema schema = mcpTool.inputSchema();

                    Tool.InputSchema.Properties.Builder propsBuilder = Tool.InputSchema.Properties.builder();
                    if (schema != null && schema.properties() != null) {
                        schema.properties().forEach((key, val) ->
                                propsBuilder.putAdditionalProperty(key, JsonValue.from(val)));
                    }

                    Tool.InputSchema.Builder inputSchemaBuilder = Tool.InputSchema.builder()
                            .properties(propsBuilder.build());
                    if (schema != null && schema.required() != null) {
                        inputSchemaBuilder.required(schema.required());
                    }

                    return Tool.builder()
                            .name(mcpTool.name())
                            .description(mcpTool.description() != null ? mcpTool.description() : "")
                            .inputSchema(inputSchemaBuilder.build())
                            .build();
                })
                .collect(Collectors.toList());
    }

    /** Convert the assistant's response content blocks into a MessageParam for the next turn. */
    private MessageParam buildAssistantTurn(List<ContentBlock> content) {
        List<ContentBlockParam> blocks = content.stream()
                .map(block -> {
                    if (block.isText()) {
                        return ContentBlockParam.ofText(
                                TextBlockParam.builder().text(block.asText().text()).build());
                    }
                    // tool_use block — echo back id, name, and input
                    ToolUseBlock tu = block.asToolUse();
                    Map<String, JsonValue> inputProps = tu._input().convert(new TypeReference<>() {});
                    ToolUseBlockParam.Input input = ToolUseBlockParam.Input.builder()
                            .additionalProperties(inputProps)
                            .build();
                    return ContentBlockParam.ofToolUse(
                            ToolUseBlockParam.builder()
                                    .id(tu.id())
                                    .name(tu.name())
                                    .input(input)
                                    .build());
                })
                .collect(Collectors.toList());

        return MessageParam.builder()
                .role(MessageParam.Role.ASSISTANT)
                .contentOfBlockParams(blocks)
                .build();
    }
}
