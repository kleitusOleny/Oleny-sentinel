package com.server.sentinel.controller;

import com.server.sentinel.service.AuthService;
import com.server.sentinel.service.ServerUserService;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
@CrossOrigin(origins = "*")
public class ServerUserController {

    private final ServerUserService serverUserService;
    private final AuthService authService;

    public ServerUserController(ServerUserService serverUserService, AuthService authService) {
        this.serverUserService = serverUserService;
        this.authService = authService;
    }

    @GetMapping
    public Map<String, Object> listUsers(@RequestParam(defaultValue = "false") boolean includeSystem) {
        return Map.of(
                "status", "success",
                "users", serverUserService.listUsers(includeSystem),
                "groups", serverUserService.listGroups(),
                "execMode", serverUserService.getExecMode()
        );
    }

    @PostMapping
    @SuppressWarnings("unchecked")
    public Map<String, Object> createUser(@RequestBody Map<String, Object> payload) {
        try {
            String username = asString(payload.get("username"));
            String password = asString(payload.get("password"));
            String fullName = asString(payload.get("fullName"));
            String shell = asString(payload.get("shell"));
            List<String> groups = payload.get("groups") instanceof List<?> rawList
                    ? rawList.stream().map(String::valueOf).toList()
                    : Collections.emptyList();
            boolean createHome = asBoolean(payload.get("createHome"), true);
            boolean enableLinger = asBoolean(payload.get("enableLinger"), false);

            serverUserService.createUser(username, password, fullName, shell, groups, createHome, enableLinger);
            return Map.of("status", "success", "message", "Đã tạo user " + username + " thành công.");
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @DeleteMapping("/{username}")
    public Map<String, Object> deleteUser(
            @PathVariable String username,
            @RequestParam(defaultValue = "false") boolean removeHome) {
        try {
            serverUserService.deleteUser(username, removeHome);
            return Map.of("status", "success", "message", "Đã xóa user " + username + " thành công.");
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @PostMapping("/{username}/password")
    public Map<String, Object> changePassword(
            @PathVariable String username,
            @RequestBody Map<String, Object> payload) {
        try {
            String password = asString(payload.get("password"));
            serverUserService.setPassword(username, password);
            return Map.of("status", "success", "message", "Đã cập nhật mật khẩu cho " + username + ".");
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @PostMapping("/{username}/lock")
    public Map<String, Object> toggleLock(
            @PathVariable String username,
            @RequestBody Map<String, Object> payload) {
        try {
            boolean locked = asBoolean(payload.get("locked"), true);
            serverUserService.setLocked(username, locked);
            return Map.of(
                    "status", "success",
                    "message", locked ? "Đã khóa user " + username + "." : "Đã mở khóa user " + username + "."
            );
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @PutMapping("/{username}/groups")
    public Map<String, Object> updateGroups(
            @PathVariable String username,
            @RequestBody Map<String, Object> payload) {
        try {
            List<String> groups = payload.get("groups") instanceof List<?> rawList
                    ? rawList.stream().map(String::valueOf).toList()
                    : Collections.emptyList();
            serverUserService.updateGroups(username, groups);
            return Map.of("status", "success", "message", "Đã cập nhật nhóm cho " + username + ".");
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @PostMapping("/{username}/linger")
    public Map<String, Object> toggleLinger(
            @PathVariable String username,
            @RequestBody Map<String, Object> payload) {
        try {
            boolean enabled = asBoolean(payload.get("enabled"), false);
            serverUserService.setLinger(username, enabled);
            return Map.of(
                    "status", "success",
                    "message", enabled ? "Đã bật systemd linger cho " + username + "." : "Đã tắt systemd linger cho " + username + "."
            );
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @GetMapping("/sentinel-access")
    public Map<String, Object> listSentinelAccess() {
        return Map.of(
                "status", "success",
                "emails", authService.getAllowedEmailsSorted()
        );
    }

    @PostMapping("/sentinel-access")
    public Map<String, Object> addSentinelAccess(@RequestBody Map<String, String> payload) {
        try {
            List<String> emails = authService.addAllowedEmail(payload.get("email"));
            return Map.of("status", "success", "emails", emails);
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    @DeleteMapping("/sentinel-access")
    public Map<String, Object> removeSentinelAccess(@RequestParam String email) {
        try {
            List<String> emails = authService.removeAllowedEmail(email);
            return Map.of("status", "success", "emails", emails);
        } catch (Exception e) {
            return Map.of("status", "error", "message", String.valueOf(e.getMessage()));
        }
    }

    private String asString(Object val) {
        return val != null ? String.valueOf(val) : "";
    }

    private boolean asBoolean(Object val, boolean defaultValue) {
        if (val instanceof Boolean b) {
            return b;
        }
        if (val != null) {
            return Boolean.parseBoolean(String.valueOf(val));
        }
        return defaultValue;
    }
}
