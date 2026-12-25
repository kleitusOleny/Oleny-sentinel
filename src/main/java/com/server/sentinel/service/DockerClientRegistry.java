package com.server.sentinel.service;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.transport.DockerHttpClient;
import com.github.dockerjava.zerodep.ZerodepDockerHttpClient;
import com.server.sentinel.model.DockerSocketEndpoint;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Manages cached DockerClient instances per discovered Docker socket endpoint.
 */
@Service
public class DockerClientRegistry {

    private static final Logger log = LoggerFactory.getLogger(DockerClientRegistry.class);

    private final DockerSocketDiscovery discovery;
    private final Function<String, DockerClient> clientFactory;
    private final ConcurrentHashMap<String, DockerClient> clientsByHost = new ConcurrentHashMap<>();

    @Autowired
    public DockerClientRegistry(DockerSocketDiscovery discovery) {
        this(discovery, DockerClientRegistry::createDefaultClient);
    }

    public DockerClientRegistry(DockerSocketDiscovery discovery, Function<String, DockerClient> clientFactory) {
        this.discovery = discovery;
        this.clientFactory = clientFactory;
    }

    public List<DockerSocketEndpoint> getEndpoints() {
        return discovery.discoverEndpoints();
    }

    public Optional<DockerSocketEndpoint> findEndpointByOwner(String owner) {
        if (owner == null || owner.isBlank()) {
            return Optional.empty();
        }
        String target = owner.trim();
        return getEndpoints().stream()
                .filter(e -> e.owner().equalsIgnoreCase(target)
                        || e.socketPath().equals(target)
                        || e.dockerHost().equals(target))
                .findFirst();
    }

    public DockerClient getClient(DockerSocketEndpoint endpoint) {
        return clientsByHost.computeIfAbsent(endpoint.dockerHost(), host -> {
            log.info("Initializing Docker client for owner={} host={}", endpoint.owner(), host);
            return clientFactory.apply(host);
        });
    }

    private static DockerClient createDefaultClient(String dockerHost) {
        DefaultDockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder()
                .withDockerHost(dockerHost)
                .build();

        DockerHttpClient httpClient = new ZerodepDockerHttpClient.Builder()
                .dockerHost(config.getDockerHost())
                .sslConfig(config.getSSLConfig())
                .connectionTimeout(Duration.ofSeconds(5))
                .responseTimeout(Duration.ofSeconds(15))
                .build();

        return DockerClientImpl.getInstance(config, httpClient);
    }

    @PreDestroy
    public void closeAll() {
        clientsByHost.forEach((host, client) -> {
            try {
                client.close();
            } catch (IOException e) {
                log.warn("Error closing DockerClient for host={}: {}", host, e.getMessage());
            }
        });
        clientsByHost.clear();
    }
}
