package com.sk.k8agent.service;

import com.google.gson.reflect.TypeToken;
import io.kubernetes.client.openapi.ApiClient;
import io.kubernetes.client.openapi.ApiException;
import io.kubernetes.client.openapi.apis.CoreV1Api;
import io.kubernetes.client.openapi.models.V1ContainerState;
import io.kubernetes.client.openapi.models.V1ContainerStateTerminated;
import io.kubernetes.client.openapi.models.V1ContainerStatus;
import io.kubernetes.client.openapi.models.V1Pod;
import io.kubernetes.client.util.Watch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class K8WatchService {

    private static final Logger log = LoggerFactory.getLogger(K8WatchService.class);
    private static final int RESTART_THRESHOLD = 3;

    private final ApiClient apiClient;
    private final ClaudeAnalysisService claudeAnalysisService;
    private final SlackNotificationService slackNotificationService;
    private final Map<String, Integer> restartTracker = new ConcurrentHashMap<>();

    public K8WatchService(ApiClient apiClient,
                          ClaudeAnalysisService claudeAnalysisService,
                          SlackNotificationService slackNotificationService) {
        this.apiClient = apiClient;
        this.claudeAnalysisService = claudeAnalysisService;
        this.slackNotificationService = slackNotificationService;
    }

    @Scheduled(fixedDelayString = "${k8agent.job.interval}", initialDelay = 0)
    public void findPodsInRestartLoop() throws ApiException {
        log.info("K8WatchService: starting pod watch for all namespaces");
        CoreV1Api api = new CoreV1Api(apiClient);

        Watch<V1Pod> watch = Watch.createWatch(apiClient,
                api.listPodForAllNamespaces()
                        .watch(true)
                        .buildCall(null),
                new TypeToken<Watch.Response<V1Pod>>() {}.getType());

        for (Watch.Response<V1Pod> event : watch) {
            handleEvent(event);
        }
        log.info("K8WatchService: pod watch stream closed");
    }

    private void handleEvent(Watch.Response<V1Pod> event) {
        String type = event.type; // ADDED, MODIFIED, DELETED
        V1Pod pod = event.object;

        if (pod.getStatus() == null || pod.getStatus().getContainerStatuses() == null) {
            return;
        }

        String podName = pod.getMetadata().getName();
        String namespace = pod.getMetadata().getNamespace();

        for (V1ContainerStatus containerStatus : pod.getStatus().getContainerStatuses()) {
            String containerName = containerStatus.getName();
            int restartCount = containerStatus.getRestartCount();

            String key = namespace + "/" + podName + "/" + containerName;
            int previousRestarts = restartTracker.getOrDefault(key, 0);

            if (restartCount > previousRestarts) {
                int newRestarts = restartCount - previousRestarts;
                log.info("[{}] Pod={} Container={} restarted {} time(s). Total: {}",
                        type, podName, containerName, newRestarts, restartCount);

                if (restartCount >= RESTART_THRESHOLD) {
                    onExcessiveRestarts(namespace, podName, containerName, restartCount, containerStatus);
                }
            }

            restartTracker.put(key, restartCount);
        }
    }

    private void onExcessiveRestarts(String namespace, String podName, String containerName,
                                     int restartCount, V1ContainerStatus containerStatus) {
        log.warn("ALERT: {}/{} container '{}' has restarted {} times!",
                namespace, podName, containerName, restartCount);

        String exitReason = null;
        Integer exitCode = null;
        V1ContainerState state = containerStatus.getLastState();
        if (state != null && state.getTerminated() != null) {
            V1ContainerStateTerminated term = state.getTerminated();
            exitReason = term.getReason();
            exitCode = term.getExitCode();
            log.warn("Last exit: reason={} exitCode={} message={}",
                    term.getReason(), term.getExitCode(), term.getMessage());
        }

        String analysis = claudeAnalysisService.analyzeRestartLoop(
                namespace, podName, containerName, restartCount, exitReason, exitCode);

        String slackMsg = "*K8s Alert* — `%s/%s` container `%s` restarted *%d* times.\n\n*Analysis:*\n%s"
                .formatted(namespace, podName, containerName, restartCount, analysis);
        log.info("Analysis Result is={}", slackMsg);
      //  slackNotificationService.send(slackMsg);
    }
}
