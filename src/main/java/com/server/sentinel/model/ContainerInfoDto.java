package com.server.sentinel.model;

import com.github.dockerjava.api.model.Container;

/**
 * Container summary DTO enriched with multi-socket ownership metadata.
 */
public record ContainerInfoDto(
        String id,
        String[] names,
        String name,
        String image,
        String imageId,
        String command,
        Long created,
        String state,
        String status,
        String owner,
        String dockerContext,
        String socketPath,
        boolean rootless,
        String containerKey
) {
    public static ContainerInfoDto from(Container container, DockerSocketEndpoint endpoint) {
        String id = container.getId() != null ? container.getId() : "";
        String[] rawNames = container.getNames();
        String[] names = rawNames != null ? rawNames : new String[0];
        String primaryName = extractPrimaryName(names);
        String owner = endpoint.owner();
        return new ContainerInfoDto(
                id,
                names,
                primaryName,
                container.getImage(),
                container.getImageId(),
                container.getCommand(),
                container.getCreated(),
                container.getState(),
                container.getStatus(),
                owner,
                owner,
                endpoint.socketPath(),
                endpoint.rootless(),
                buildContainerKey(owner, id)
        );
    }

    public static String extractPrimaryName(String[] names) {
        if (names == null || names.length == 0 || names[0] == null) {
            return "unknown";
        }
        String n = names[0].trim();
        return n.startsWith("/") ? n.substring(1) : n;
    }

    public static String buildContainerKey(String owner, String id) {
        String safeOwner = (owner == null || owner.isBlank()) ? "system" : owner.trim();
        String safeId = id != null ? id.trim() : "";
        return safeOwner + ":" + safeId;
    }
}
