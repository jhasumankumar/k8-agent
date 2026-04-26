package com.sk.k8agent.config;

import io.kubernetes.client.openapi.ApiClient;
import io.kubernetes.client.util.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.File;
import java.io.IOException;

@Configuration
public class K8ClientConfig {

    private static final Logger log = LoggerFactory.getLogger(K8ClientConfig.class);

    private static boolean isRunningInCluster() {
        return System.getenv(Config.ENV_SERVICE_HOST) != null
                && new File(Config.SERVICEACCOUNT_CA_PATH).exists();
    }

    @Bean
    public ApiClient apiClient() {
        try {
            ApiClient client;
            if (isRunningInCluster()) {
                log.info("K8s: in-cluster environment detected, using service account credentials");
                client = Config.fromCluster();
            } else {
                log.info("K8s: local environment detected, using ~/.kube/config (minikube)");
                client = Config.defaultClient();
            }
            io.kubernetes.client.openapi.Configuration.setDefaultApiClient(client);
            log.info("K8s ApiClient initialised; basePath={}", client.getBasePath());
            return client;
        } catch (IOException e) {
            log.error("K8s: failed to read Kubernetes configuration — {}", e.getMessage(), e);
            throw new BeanCreationException("apiClient",
                    "Failed to initialise Kubernetes ApiClient: " + e.getMessage(), e);
        } catch (IllegalStateException e) {
            log.error("K8s: malformed in-cluster environment variables — {}", e.getMessage(), e);
            throw new BeanCreationException("apiClient",
                    "Kubernetes in-cluster env vars are malformed: " + e.getMessage(), e);
        }
    }
}
