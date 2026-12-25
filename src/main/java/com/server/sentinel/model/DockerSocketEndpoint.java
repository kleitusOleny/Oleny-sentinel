package com.server.sentinel.model;

/**
 * Represents a Docker daemon socket endpoint (system root or isolated rootless user).
 */
public record DockerSocketEndpoint(
        String owner,
        String socketPath,
        String dockerHost,
        boolean rootless,
        Integer uid
) {
    public String dockerContext() {
        return owner;
    }
}
