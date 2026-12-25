package com.server.sentinel.service;

import com.server.sentinel.model.DockerSocketEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Discovers and normalizes Docker daemon sockets across system and rootless user runtimes.
 */
@Component
public class DockerSocketDiscovery {

    private static final Logger log = LoggerFactory.getLogger(DockerSocketDiscovery.class);
    private static final Pattern UID_DIR_PATTERN = Pattern.compile("^\\d+$");
    private static final Pattern ROOTLESS_SOCKET_PATTERN = Pattern.compile("/run/user/(\\d+)/docker\\.sock$");

    public static final String DEFAULT_SYSTEM_OWNER = "system";
    public static final String DEFAULT_LINUX_SOCKET_PATH = "/var/run/docker.sock";
    public static final String DEFAULT_LINUX_DOCKER_HOST = "unix://" + DEFAULT_LINUX_SOCKET_PATH;
    public static final String DEFAULT_WINDOWS_SOCKET_PATH = "//./pipe/docker_engine";
    public static final String DEFAULT_WINDOWS_DOCKER_HOST = "npipe://" + DEFAULT_WINDOWS_SOCKET_PATH;

    private final String configuredSockets;
    private final boolean discoverRootless;
    private final Path rootlessRunDir;
    private final Path passwdPath;
    private final boolean windowsOs;

    @Autowired
    public DockerSocketDiscovery(
            @Value("${sentinel.docker.sockets:}") String configuredSockets,
            @Value("${sentinel.docker.discover-rootless:true}") boolean discoverRootless,
            @Value("${sentinel.docker.rootless-run-dir:/run/user}") String rootlessRunDir,
            @Value("${sentinel.docker.passwd-path:/host/etc/passwd}") String passwdPath
    ) {
        this(
                configuredSockets,
                discoverRootless,
                Path.of(rootlessRunDir),
                Path.of(passwdPath),
                System.getProperty("os.name", "").toLowerCase().contains("win")
        );
    }

    public DockerSocketDiscovery(
            String configuredSockets,
            boolean discoverRootless,
            Path rootlessRunDir,
            Path passwdPath,
            boolean windowsOs
    ) {
        this.configuredSockets = configuredSockets != null ? configuredSockets : "";
        this.discoverRootless = discoverRootless;
        this.rootlessRunDir = rootlessRunDir;
        this.passwdPath = passwdPath;
        this.windowsOs = windowsOs;
    }

    public List<DockerSocketEndpoint> discoverEndpoints() {
        Map<String, DockerSocketEndpoint> bySocketPath = new LinkedHashMap<>();
        Map<Integer, String> uidToUser = readPasswdMap();

        // 1. Explicit configuration takes highest priority
        if (!configuredSockets.isBlank()) {
            for (String rawEntry : configuredSockets.split(",")) {
                String entry = rawEntry.trim();
                if (entry.isEmpty()) {
                    continue;
                }
                DockerSocketEndpoint endpoint = parseExplicitEntry(entry, uidToUser);
                if (endpoint != null) {
                    bySocketPath.putIfAbsent(endpoint.socketPath(), endpoint);
                }
            }
        }

        // 2. Ensure default system endpoint is present
        DockerSocketEndpoint defaultSystem = windowsOs
                ? new DockerSocketEndpoint(DEFAULT_SYSTEM_OWNER, DEFAULT_WINDOWS_SOCKET_PATH, DEFAULT_WINDOWS_DOCKER_HOST, false, null)
                : new DockerSocketEndpoint(DEFAULT_SYSTEM_OWNER, DEFAULT_LINUX_SOCKET_PATH, DEFAULT_LINUX_DOCKER_HOST, false, null);

        if (!bySocketPath.containsKey(defaultSystem.socketPath())) {
            boolean hasSystemOwner = bySocketPath.values().stream()
                    .anyMatch(e -> DEFAULT_SYSTEM_OWNER.equalsIgnoreCase(e.owner()));
            if (!hasSystemOwner) {
                bySocketPath.put(defaultSystem.socketPath(), defaultSystem);
            }
        }

        // 3. Dynamically discover rootless Docker sockets under rootlessRunDir (e.g. /run/user/<uid>/docker.sock)
        if (discoverRootless && rootlessRunDir != null && Files.isDirectory(rootlessRunDir)) {
            try (Stream<Path> dirs = Files.list(rootlessRunDir)) {
                dirs.filter(Files::isDirectory)
                        .sorted()
                        .forEach(dir -> {
                            String dirName = dir.getFileName() != null ? dir.getFileName().toString() : "";
                            if (!UID_DIR_PATTERN.matcher(dirName).matches()) {
                                return;
                            }
                            Path sockFile = dir.resolve("docker.sock");
                            if (!Files.exists(sockFile)) {
                                return;
                            }
                            int uid;
                            try {
                                uid = Integer.parseInt(dirName);
                            } catch (NumberFormatException ignored) {
                                return;
                            }
                            String normalizedPath = normalizeUnixSocketPath(sockFile.toString());
                            if (bySocketPath.containsKey(normalizedPath)) {
                                return;
                            }
                            String owner = uidToUser.getOrDefault(uid, "uid-" + uid);
                            bySocketPath.put(
                                    normalizedPath,
                                    new DockerSocketEndpoint(owner, normalizedPath, "unix://" + normalizedPath, true, uid)
                            );
                        });
            } catch (IOException e) {
                log.warn("Failed to scan rootless Docker run dir [{}]: {}", rootlessRunDir, e.getMessage());
            }
        }

        return new ArrayList<>(bySocketPath.values());
    }

    DockerSocketEndpoint parseExplicitEntry(String entry, Map<Integer, String> uidToUser) {
        String owner = null;
        String rawUri = entry;
        int eqIdx = entry.indexOf('=');
        if (eqIdx > 0) {
            owner = entry.substring(0, eqIdx).trim();
            rawUri = entry.substring(eqIdx + 1).trim();
        }
        if (rawUri.isEmpty()) {
            log.warn("Ignoring empty Docker socket entry: {}", entry);
            return null;
        }

        if (rawUri.startsWith("npipe://")) {
            String path = rawUri.substring("npipe://".length());
            String resolvedOwner = (owner != null && !owner.isEmpty()) ? owner : DEFAULT_SYSTEM_OWNER;
            return new DockerSocketEndpoint(resolvedOwner, path, rawUri, false, null);
        }

        String socketPath;
        String dockerHost;
        if (rawUri.startsWith("unix://")) {
            socketPath = normalizeUnixSocketPath(rawUri.substring("unix://".length()));
            dockerHost = "unix://" + socketPath;
        } else if (rawUri.startsWith("/")) {
            socketPath = normalizeUnixSocketPath(rawUri);
            dockerHost = "unix://" + socketPath;
        } else {
            // Support tcp:// or other Docker URIs if explicitly configured
            String resolvedOwner = (owner != null && !owner.isEmpty()) ? owner : DEFAULT_SYSTEM_OWNER;
            return new DockerSocketEndpoint(resolvedOwner, rawUri, rawUri, false, null);
        }

        Matcher matcher = ROOTLESS_SOCKET_PATTERN.matcher(socketPath);
        boolean rootless = matcher.find();
        Integer uid = null;
        if (rootless) {
            try {
                uid = Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
                uid = null;
            }
        }

        String resolvedOwner = owner;
        if (resolvedOwner == null || resolvedOwner.isEmpty()) {
            if (rootless && uid != null) {
                resolvedOwner = uidToUser.getOrDefault(uid, "uid-" + uid);
            } else {
                resolvedOwner = DEFAULT_SYSTEM_OWNER;
            }
        }

        return new DockerSocketEndpoint(resolvedOwner, socketPath, dockerHost, rootless, uid);
    }

    Map<Integer, String> readPasswdMap() {
        Map<Integer, String> map = new HashMap<>();
        Path candidate = resolvePasswdFile();
        if (candidate == null) {
            return map;
        }
        try {
            List<String> lines = Files.readAllLines(candidate, StandardCharsets.UTF_8);
            for (String line : lines) {
                if (line == null || line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split(":");
                if (parts.length < 3) {
                    continue;
                }
                String username = parts[0].trim();
                try {
                    int uid = Integer.parseInt(parts[2].trim());
                    if (!username.isEmpty()) {
                        map.putIfAbsent(uid, username);
                    }
                } catch (NumberFormatException ignored) {
                    // skip malformed line
                }
            }
        } catch (IOException e) {
            log.warn("Could not read passwd file [{}]: {}", candidate, e.getMessage());
        }
        return map;
    }

    private Path resolvePasswdFile() {
        if (passwdPath != null && Files.isRegularFile(passwdPath)) {
            return passwdPath;
        }
        if (!windowsOs) {
            Path fallback = Path.of("/etc/passwd");
            if (Files.isRegularFile(fallback)) {
                return fallback;
            }
        }
        return null;
    }

    private String normalizeUnixSocketPath(String rawPath) {
        String p = rawPath.trim().replace('\\', '/');
        while (p.startsWith("//")) {
            p = p.substring(1);
        }
        if (!p.startsWith("/")) {
            // Handle Windows temp paths converted for tests, or relative paths
            if (p.length() >= 2 && p.charAt(1) == ':') {
                return p;
            }
            p = "/" + p;
        }
        return p;
    }
}
