package com.server.sentinel.service;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.ExecCreateCmdResponse;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.StatisticNetworksConfig;
import com.github.dockerjava.api.model.Statistics;
import com.server.sentinel.model.ContainerInfoDto;
import com.server.sentinel.model.DockerSocketEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Service
public class DockerService {

    private static final Logger log = LoggerFactory.getLogger(DockerService.class);

    private final DockerClientRegistry clientRegistry;
    private final ConcurrentHashMap<String, DockerSocketEndpoint> endpointByContainerKey = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> lastSocketErrors = new ConcurrentHashMap<>();

    public DockerService(DockerClientRegistry clientRegistry) {
        this.clientRegistry = clientRegistry;
    }

    public record ResolvedTarget(DockerSocketEndpoint endpoint, String containerId) {}

    @Cacheable("containers")
    public List<ContainerInfoDto> getAllContainers() {
        List<DockerSocketEndpoint> endpoints = clientRegistry.getEndpoints();
        List<ContainerInfoDto> results = new ArrayList<>();
        Map<String, DockerSocketEndpoint> freshIndex = new HashMap<>();

        for (DockerSocketEndpoint endpoint : endpoints) {
            try {
                DockerClient client = clientRegistry.getClient(endpoint);
                List<Container> containers = client.listContainersCmd().withShowAll(true).exec();
                lastSocketErrors.remove(endpoint.socketPath());
                if (containers != null) {
                    for (Container c : containers) {
                        ContainerInfoDto dto = ContainerInfoDto.from(c, endpoint);
                        results.add(dto);
                        freshIndex.put(dto.containerKey(), endpoint);
                    }
                }
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                lastSocketErrors.put(endpoint.socketPath(), msg);
                log.warn("Cannot query Docker socket [owner={}, path={}]: {}", endpoint.owner(), endpoint.socketPath(), msg);
            }
        }

        endpointByContainerKey.clear();
        endpointByContainerKey.putAll(freshIndex);
        return results;
    }

    public List<ContainerInfoDto> getAllContainers(String ownerFilter) {
        List<ContainerInfoDto> all = getAllContainers();
        if (ownerFilter == null || ownerFilter.isBlank() || "all".equalsIgnoreCase(ownerFilter.trim())) {
            return all;
        }
        String target = ownerFilter.trim();
        return all.stream()
                .filter(c -> c.owner().equalsIgnoreCase(target))
                .collect(Collectors.toList());
    }

    public List<Map<String, Object>> getSocketStatuses() {
        List<DockerSocketEndpoint> endpoints = clientRegistry.getEndpoints();
        List<Map<String, Object>> statuses = new ArrayList<>();

        for (DockerSocketEndpoint endpoint : endpoints) {
            Map<String, Object> status = new LinkedHashMap<>();
            status.put("owner", endpoint.owner());
            status.put("dockerContext", endpoint.dockerContext());
            status.put("socketPath", endpoint.socketPath());
            status.put("rootless", endpoint.rootless());
            status.put("uid", endpoint.uid());

            try {
                clientRegistry.getClient(endpoint).pingCmd().exec();
                lastSocketErrors.remove(endpoint.socketPath());
                status.put("reachable", true);
                status.put("error", null);
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                lastSocketErrors.put(endpoint.socketPath(), msg);
                status.put("reachable", false);
                status.put("error", msg);
                log.warn("Docker socket health check failed [owner={}, path={}]: {}", endpoint.owner(), endpoint.socketPath(), msg);
            }
            statuses.add(status);
        }
        return statuses;
    }

    public List<ContainerInfoDto> getExitedContainers() {
        return getAllContainers().stream()
                .filter(container -> {
                    String state = container.state();
                    return state != null && state.equalsIgnoreCase("exited");
                })
                .collect(Collectors.toList());
    }

    public ResolvedTarget resolveTarget(String containerIdOrKey, String owner) {
        if (containerIdOrKey == null || containerIdOrKey.isBlank()) {
            throw new IllegalArgumentException("Container ID is required.");
        }
        String rawId = containerIdOrKey.trim();
        String resolvedOwner = (owner != null && !owner.isBlank()) ? owner.trim() : null;

        // Support composite key format "owner:containerId" when owner is omitted
        if (resolvedOwner == null && rawId.contains(":")) {
            int colonIdx = rawId.indexOf(':');
            String prefix = rawId.substring(0, colonIdx).trim();
            String suffix = rawId.substring(colonIdx + 1).trim();
            Optional<DockerSocketEndpoint> maybeEndpoint = clientRegistry.findEndpointByOwner(prefix);
            if (maybeEndpoint.isPresent() && !suffix.isEmpty()) {
                return new ResolvedTarget(maybeEndpoint.get(), suffix);
            }
        }

        // Explicit owner specified -> route directly to that socket
        if (resolvedOwner != null) {
            DockerSocketEndpoint endpoint = clientRegistry.findEndpointByOwner(resolvedOwner)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown Docker owner/context: " + resolvedOwner));
            return new ResolvedTarget(endpoint, rawId);
        }

        // Owner omitted -> search across all reachable sockets
        List<ContainerInfoDto> all = getAllContainers();
        List<ContainerInfoDto> exactMatches = all.stream()
                .filter(c -> c.id().equals(rawId)
                        || (rawId.length() >= 6 && c.id().startsWith(rawId))
                        || c.name().equals(rawId))
                .collect(Collectors.toList());

        if (exactMatches.size() == 1) {
            ContainerInfoDto match = exactMatches.get(0);
            DockerSocketEndpoint endpoint = clientRegistry.findEndpointByOwner(match.owner())
                    .orElseThrow(() -> new IllegalArgumentException("Socket not available for owner: " + match.owner()));
            return new ResolvedTarget(endpoint, match.id());
        }

        if (exactMatches.size() > 1) {
            String owners = exactMatches.stream()
                    .map(ContainerInfoDto::owner)
                    .distinct()
                    .collect(Collectors.joining(", "));
            throw new IllegalArgumentException(
                    "Ambiguous container '" + rawId + "' found across multiple contexts: " + owners + ". Please specify owner."
            );
        }

        // Fallback to system socket for backward compatibility
        DockerSocketEndpoint fallback = clientRegistry.findEndpointByOwner(DockerSocketDiscovery.DEFAULT_SYSTEM_OWNER)
                .orElseThrow(() -> new IllegalArgumentException("Container not found and no default system Docker socket is configured."));
        return new ResolvedTarget(fallback, rawId);
    }

    @CacheEvict(value = "containers", allEntries = true)
    public void startContainer(String containerId) {
        startContainer(containerId, null);
    }

    @CacheEvict(value = "containers", allEntries = true)
    public void startContainer(String containerId, String owner) {
        ResolvedTarget target = resolveTarget(containerId, owner);
        clientRegistry.getClient(target.endpoint()).startContainerCmd(target.containerId()).exec();
    }

    @CacheEvict(value = "containers", allEntries = true)
    public void stopContainer(String containerId) {
        stopContainer(containerId, null);
    }

    @CacheEvict(value = "containers", allEntries = true)
    public void stopContainer(String containerId, String owner) {
        ResolvedTarget target = resolveTarget(containerId, owner);
        clientRegistry.getClient(target.endpoint()).stopContainerCmd(target.containerId()).exec();
    }

    @CacheEvict(value = "containers", allEntries = true)
    public void restartContainer(String containerId) {
        restartContainer(containerId, null);
    }

    @CacheEvict(value = "containers", allEntries = true)
    public void restartContainer(String containerId, String owner) {
        ResolvedTarget target = resolveTarget(containerId, owner);
        clientRegistry.getClient(target.endpoint()).restartContainerCmd(target.containerId()).exec();
    }

    @CacheEvict(value = "containers", allEntries = true)
    public void removeContainer(String containerId, String owner, boolean force) {
        ResolvedTarget target = resolveTarget(containerId, owner);
        clientRegistry.getClient(target.endpoint())
                .removeContainerCmd(target.containerId())
                .withForce(force)
                .exec();
    }

    public String getContainerLogs(String containerId, int tailLines) {
        return getContainerLogs(containerId, null, tailLines);
    }

    public String getContainerLogs(String containerId, String owner, int tailLines) {
        final StringBuilder logs = new StringBuilder();
        try {
            ResolvedTarget target = resolveTarget(containerId, owner);
            clientRegistry.getClient(target.endpoint())
                    .logContainerCmd(target.containerId())
                    .withStdOut(true)
                    .withStdErr(true)
                    .withTail(tailLines)
                    .exec(new ResultCallback.Adapter<Frame>() {
                        @Override
                        public void onNext(Frame item) {
                            logs.append(new String(item.getPayload(), StandardCharsets.UTF_8));
                        }
                    }).awaitCompletion(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            return "Loi khi lay logs container: " + e.getMessage();
        }
        return logs.toString();
    }

    public Map<String, Object> inspectContainer(String containerId, String owner) {
        ResolvedTarget target = resolveTarget(containerId, owner);
        InspectContainerResponse response = clientRegistry.getClient(target.endpoint())
                .inspectContainerCmd(target.containerId())
                .exec();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", response.getId());
        result.put("name", response.getName() != null ? response.getName().replaceFirst("^/", "") : "unknown");
        result.put("owner", target.endpoint().owner());
        result.put("dockerContext", target.endpoint().dockerContext());
        result.put("socketPath", target.endpoint().socketPath());
        result.put("rootless", target.endpoint().rootless());
        result.put("created", response.getCreated());
        result.put("path", response.getPath());
        result.put("args", response.getArgs());
        result.put("state", response.getState());
        result.put("image", response.getImageId());
        result.put("config", response.getConfig());
        result.put("networkSettings", response.getNetworkSettings());
        result.put("mounts", response.getMounts());
        return result;
    }

    public Map<String, Object> getContainerStats(String containerId, String owner) {
        ResolvedTarget target = resolveTarget(containerId, owner);
        AtomicReference<Statistics> statsRef = new AtomicReference<>();

        try {
            clientRegistry.getClient(target.endpoint())
                    .statsCmd(target.containerId())
                    .withNoStream(true)
                    .exec(new ResultCallback.Adapter<Statistics>() {
                        @Override
                        public void onNext(Statistics item) {
                            statsRef.set(item);
                        }
                    })
                    .awaitCompletion(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while collecting container stats", e);
        }

        Statistics stats = statsRef.get();
        double cpuPercent = calculateCpuPercent(stats);
        long memUsage = 0L;
        long memLimit = 0L;
        if (stats != null && stats.getMemoryStats() != null) {
            if (stats.getMemoryStats().getUsage() != null) {
                memUsage = stats.getMemoryStats().getUsage();
            }
            if (stats.getMemoryStats().getLimit() != null) {
                memLimit = stats.getMemoryStats().getLimit();
            }
        }
        double memPercent = memLimit > 0 ? ((double) memUsage / memLimit) * 100.0 : 0.0;

        long rxBytes = 0L;
        long txBytes = 0L;
        if (stats != null && stats.getNetworks() != null) {
            for (StatisticNetworksConfig net : stats.getNetworks().values()) {
                if (net.getRxBytes() != null) {
                    rxBytes += net.getRxBytes();
                }
                if (net.getTxBytes() != null) {
                    txBytes += net.getTxBytes();
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", target.containerId());
        result.put("owner", target.endpoint().owner());
        result.put("dockerContext", target.endpoint().dockerContext());
        result.put("socketPath", target.endpoint().socketPath());
        result.put("rootless", target.endpoint().rootless());
        result.put("cpuPercent", Math.round(cpuPercent * 100.0) / 100.0);
        result.put("memoryUsageBytes", memUsage);
        result.put("memoryLimitBytes", memLimit);
        result.put("memoryUsageMB", Math.round((memUsage / (1024.0 * 1024.0)) * 100.0) / 100.0);
        result.put("memoryLimitMB", Math.round((memLimit / (1024.0 * 1024.0)) * 100.0) / 100.0);
        result.put("memoryPercent", Math.round(memPercent * 100.0) / 100.0);
        result.put("networkRxBytes", rxBytes);
        result.put("networkTxBytes", txBytes);
        return result;
    }

    public Map<String, Object> execInContainer(String containerId, String owner, String command) {
        Map<String, Object> result = new HashMap<>();
        final StringBuilder output = new StringBuilder();

        try {
            ResolvedTarget target = resolveTarget(containerId, owner);
            DockerClient client = clientRegistry.getClient(target.endpoint());

            ExecCreateCmdResponse execCreate = client.execCreateCmd(target.containerId())
                    .withAttachStdout(true)
                    .withAttachStderr(true)
                    .withCmd("/bin/sh", "-c", command)
                    .exec();

            boolean finished = client.execStartCmd(execCreate.getId())
                    .exec(new ResultCallback.Adapter<Frame>() {
                        @Override
                        public void onNext(Frame item) {
                            output.append(new String(item.getPayload(), StandardCharsets.UTF_8));
                        }
                    })
                    .awaitCompletion(15, TimeUnit.SECONDS);

            if (!finished) {
                result.put("status", "timeout");
                result.put("message", "Container command timed out after 15 seconds");
                result.put("output", output.toString() + "\n... [Execution timed out] ...");
                result.put("exitCode", 124);
                return result;
            }

            result.put("status", "success");
            result.put("output", output.toString());
            result.put("exitCode", 0);
            result.put("owner", target.endpoint().owner());
            result.put("socketPath", target.endpoint().socketPath());
            return result;
        } catch (Exception e) {
            result.put("status", "error");
            result.put("message", e.getMessage());
            result.put("output", "Container exec error: " + e.getMessage());
            result.put("exitCode", -1);
            return result;
        }
    }

    private double calculateCpuPercent(Statistics stats) {
        if (stats == null || stats.getCpuStats() == null || stats.getPreCpuStats() == null) {
            return 0.0;
        }
        if (stats.getCpuStats().getCpuUsage() == null || stats.getPreCpuStats().getCpuUsage() == null) {
            return 0.0;
        }
        Long totalUsage = stats.getCpuStats().getCpuUsage().getTotalUsage();
        Long preTotalUsage = stats.getPreCpuStats().getCpuUsage().getTotalUsage();
        Long systemUsage = stats.getCpuStats().getSystemCpuUsage();
        Long preSystemUsage = stats.getPreCpuStats().getSystemCpuUsage();
        if (totalUsage == null || preTotalUsage == null || systemUsage == null || preSystemUsage == null) {
            return 0.0;
        }
        long cpuDelta = totalUsage - preTotalUsage;
        long systemDelta = systemUsage - preSystemUsage;
        if (cpuDelta <= 0 || systemDelta <= 0) {
            return 0.0;
        }
        Long onlineCpus = stats.getCpuStats().getOnlineCpus();
        int cpuCount = (onlineCpus != null && onlineCpus > 0)
                ? onlineCpus.intValue()
                : (stats.getCpuStats().getCpuUsage().getPercpuUsage() != null
                        && !stats.getCpuStats().getCpuUsage().getPercpuUsage().isEmpty()
                        ? stats.getCpuStats().getCpuUsage().getPercpuUsage().size()
                        : 1);
        return ((double) cpuDelta / systemDelta) * cpuCount * 100.0;
    }
}
