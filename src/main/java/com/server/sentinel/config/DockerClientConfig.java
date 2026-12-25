package com.server.sentinel.config;

import com.github.dockerjava.api.DockerClient;
import com.server.sentinel.model.DockerSocketEndpoint;
import com.server.sentinel.service.DockerClientRegistry;
import com.server.sentinel.service.DockerSocketDiscovery;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DockerClientConfig {
    @Bean
    public DockerClient dockerClient(DockerClientRegistry registry) {
        DockerSocketEndpoint defaultEndpoint = registry.findEndpointByOwner(DockerSocketDiscovery.DEFAULT_SYSTEM_OWNER)
                .orElseGet(() -> registry.getEndpoints().get(0));
        return registry.getClient(defaultEndpoint);
    }
}
