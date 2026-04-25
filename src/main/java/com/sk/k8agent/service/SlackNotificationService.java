package com.sk.k8agent.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

@Service
public class SlackNotificationService {

    private static final Logger log = LoggerFactory.getLogger(SlackNotificationService.class);

    private final WebClient webClient;
    private final String webhookUrl;

    public SlackNotificationService(WebClient.Builder webClientBuilder,
                                    @Value("${k8agent.slack.webhook-url}") String webhookUrl) {
        this.webClient = webClientBuilder.build();
        this.webhookUrl = webhookUrl;
    }

    public void send(String message) {
        webClient.post()
                .uri(webhookUrl)
                .bodyValue(Map.of("text", message))
                .retrieve()
                .bodyToMono(String.class)
                .doOnError(e -> log.error("Slack: failed to send notification — {}", e.getMessage(), e))
                .subscribe();
    }
}
