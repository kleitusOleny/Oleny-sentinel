package com.server.sentinel.model;

import java.util.List;

/**
 * Represents a Linux user account on the host server enriched with Docker & systemd metadata.
 */
public record ServerUserDto(
        String username,
        int uid,
        int gid,
        String primaryGroup,
        String fullName,
        String homeDir,
        String shell,
        List<String> groups,
        boolean systemUser,
        boolean sudoAccess,
        boolean dockerAccess,
        boolean rootlessDocker,
        int containerCount,
        boolean lingerEnabled,
        boolean locked,
        String roleBadge
) {}
