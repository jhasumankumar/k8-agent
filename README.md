# k8-agent

A Spring Boot service that watches Kubernetes pods for restart loops, uses an MCP server and Anthropic Claude to diagnose the root cause, and (optionally) sends the analysis to Slack.

## How it works

1. **Pod watch** — On startup and every `k8agent.job.interval` (default: 5 minutes), the agent opens a Kubernetes watch stream across all namespaces. It tracks the restart count of every container using an in-memory map.

2. **Threshold alert** — When a container's restart count reaches `RESTART_THRESHOLD` (default: 3), `K8WatchService` triggers an analysis. The last exit reason and exit code are extracted from the pod's `lastState.terminated` field.

3. **Agentic analysis via MCP + Anthropic** — `ClaudeAnalysisService` calls `claude-opus-4-6` and passes it all available tools from the configured MCP server. Claude drives the investigation autonomously — it may call MCP tools multiple times (up to 10 iterations) before producing a final diagnosis and remediation recommendation.

4. **Slack notification** — The analysis result is passed to `SlackNotificationService`. Slack is currently **disabled** (see configuration).

## Configuration

All configuration lives in `src/main/resources/application.yaml`. Key properties:

```yaml
k8agent:
  job:
    interval: 5m          # pod watch poll interval

  mcp:
    url: ${MCP_URL:http://localhost:8080}   # MCP server base URL (override via MCP_URL env var)
    sse-endpoint: /sse                       # SSE endpoint path on the MCP server

  slack:
    enabled: false                           # set to true to enable Slack alerts
    webhook-url: ${SLACK_WEBHOOK_URL:}       # Slack Incoming Webhook URL
```

### Anthropic

The Anthropic API key is read from the `ANTHROPIC_API_KEY` environment variable by the `anthropic-java` SDK (`AnthropicOkHttpClient.fromEnv()`). No YAML config is needed.

```bash
export ANTHROPIC_API_KEY=ant-ant-...
```

Model and token limit are set directly in `ClaudeAnalysisService`:
- Model: `claude-opus-4-6`
- Max tokens per response: `1024`

### Kubernetes

When running **locally**, the agent connects to the cluster configured in `~/.kube/config` (e.g. minikube).

When running **inside a cluster** as a pod, it automatically uses the pod's mounted service account credentials. The pod needs `get`, `list`, and `watch` permissions on `pods` across all namespaces.

### MCP server

The agent connects to the MCP server over SSE on startup. If the server is unreachable, the agent starts anyway and logs a warning — tools will be unavailable until the server becomes reachable.

Override the URL at runtime:

```bash
export MCP_URL=http://my-mcp-server:8080
```

## Running locally

```bash
# Start the MCP server first (must be on a different port than this app)
# Then run the agent
export ANTHROPIC_API_KEY=ant-ant-...
export MCP_URL=http://localhost:8080

./mvnw spring-boot:run -Dspring-boot.run.arguments="--server.port=8081"
```

## Build

```bash
./mvnw clean package
./mvnw test
```
