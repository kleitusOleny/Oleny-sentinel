package com.server.sentinel.controller;

import com.server.sentinel.model.ContainerInfoDto;
import com.server.sentinel.service.AutoHealService;
import com.server.sentinel.service.DiscordBotService;
import com.server.sentinel.service.DockerService;
import com.server.sentinel.service.SettingsService;
import com.server.sentinel.service.SystemService;
import com.server.sentinel.service.SystemStatsHistoryService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*") // Cho phép Svelte gọi API từ server khác
public class DashboardController {

    private final DockerService dockerService;
    private final SystemService systemService;
    private final AutoHealService autoHealService;
    private final SystemStatsHistoryService statsHistoryService;
    private final SettingsService settingsService;
    private final DiscordBotService discordBotService;

    public DashboardController(
            DockerService dockerService,
            SystemService systemService,
            AutoHealService autoHealService,
            SystemStatsHistoryService statsHistoryService,
            SettingsService settingsService,
            DiscordBotService discordBotService) {
        this.dockerService = dockerService;
        this.systemService = systemService;
        this.autoHealService = autoHealService;
        this.statsHistoryService = statsHistoryService;
        this.settingsService = settingsService;
        this.discordBotService = discordBotService;
    }

    @GetMapping("/containers")
    public List<ContainerInfoDto> getContainers(@RequestParam(required = false) String owner) {
        return dockerService.getAllContainers(owner);
    }

    @GetMapping("/containers/sockets")
    public List<Map<String, Object>> getDockerSockets() {
        return dockerService.getSocketStatuses();
    }

    @GetMapping("/system/stats")
    public Map<String, Object> getSystemStats() {
        return systemService.getSystemStatsSnapshot();
    }

    @PostMapping("/containers/{id}/start")
    public Map<String, String> startContainer(
            @PathVariable String id,
            @RequestParam(required = false) String owner) {
        try {
            dockerService.startContainer(id, owner);
            return Map.of("status", "success", "message", "Container started successfully");
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @PostMapping("/containers/{id}/stop")
    public Map<String, String> stopContainer(
            @PathVariable String id,
            @RequestParam(required = false) String owner) {
        try {
            dockerService.stopContainer(id, owner);
            return Map.of("status", "success", "message", "Container stopped successfully");
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @PostMapping("/containers/{id}/restart")
    public Map<String, String> restartContainer(
            @PathVariable String id,
            @RequestParam(required = false) String owner) {
        try {
            dockerService.restartContainer(id, owner);
            return Map.of("status", "success", "message", "Container restarted successfully");
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @DeleteMapping("/containers/{id}")
    public Map<String, String> removeContainer(
            @PathVariable String id,
            @RequestParam(required = false) String owner,
            @RequestParam(defaultValue = "false") boolean force) {
        try {
            dockerService.removeContainer(id, owner, force);
            return Map.of("status", "success", "message", "Container removed successfully");
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @GetMapping("/auto-heal/whitelist")
    public List<String> getWhitelist() {
        return autoHealService.getWhitelist();
    }

    @PostMapping("/auto-heal/whitelist/toggle")
    public Map<String, Object> toggleWhitelist(@RequestBody Map<String, String> payload) {
        String name = payload.get("name");
        String owner = payload.get("owner");
        if (name == null || name.trim().isEmpty()) {
            return Map.of("status", "error", "message", "Container name is required");
        }
        autoHealService.toggleWhitelist(owner, name);
        return Map.of(
            "status", "success",
            "whitelist", autoHealService.getWhitelist(),
            "isAllowed", autoHealService.isAllowed(owner, name)
        );
    }

    @GetMapping("/containers/{id}/logs")
    public Map<String, String> getContainerLogs(
            @PathVariable String id,
            @RequestParam(required = false) String owner,
            @RequestParam(defaultValue = "100") int lines) {
        String logs = dockerService.getContainerLogs(id, owner, lines);
        return Map.of("logs", logs);
    }

    @GetMapping("/containers/{id}/inspect")
    public Map<String, Object> inspectContainer(
            @PathVariable String id,
            @RequestParam(required = false) String owner) {
        try {
            return dockerService.inspectContainer(id, owner);
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @GetMapping("/containers/{id}/stats")
    public Map<String, Object> getContainerStats(
            @PathVariable String id,
            @RequestParam(required = false) String owner) {
        try {
            return dockerService.getContainerStats(id, owner);
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @GetMapping("/system/history")
    public List<Map<String, Object>> getSystemHistory() {
        return statsHistoryService.getHistory();
    }

    @GetMapping("/settings")
    public Map<String, Object> getSettings() {
        return settingsService.getSettings();
    }

    @PostMapping("/settings")
    public Map<String, Object> updateSettings(@RequestBody Map<String, Object> payload) {
        try {
            settingsService.updateSettings(payload);
            discordBotService.restartBot(); // Tự động khởi động lại bot khi cấu hình thay đổi
            return Map.of("status", "success", "settings", settingsService.getSettings());
        } catch (Exception e) {
            return Map.of("status", "error", "message", e.getMessage());
        }
    }
}
