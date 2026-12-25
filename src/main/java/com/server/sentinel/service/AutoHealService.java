package com.server.sentinel.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AutoHealService {

    private final Set<String> whitelist = ConcurrentHashMap.newKeySet();
    private final Path whitelistPath;

    @Autowired
    public AutoHealService(@Value("${sentinel.auto-heal.allowed:}") List<String> allowedContainers) {
        this(allowedContainers, defaultWhitelistPath());
    }

    public AutoHealService(List<String> allowedContainers, Path whitelistPath) {
        this.whitelistPath = whitelistPath;
        loadWhitelist(allowedContainers);
    }

    private static Path defaultWhitelistPath() {
        String os = System.getProperty("os.name", "").toLowerCase();
        return Path.of(os.contains("win") ? "./config/whitelist.txt" : "/app/config/whitelist.txt");
    }

    private void loadWhitelist(List<String> allowedContainers) {
        File file = whitelistPath.toFile();
        if (file.exists()) {
            try {
                List<String> lines = Files.readAllLines(whitelistPath, StandardCharsets.UTF_8);
                for (String line : lines) {
                    if (line != null && !line.trim().isEmpty()) {
                        whitelist.add(line.trim());
                    }
                }
                System.out.println("Da nap whitelist tu file: " + whitelistPath + ", So luong: " + whitelist.size());
                return;
            } catch (IOException e) {
                System.err.println("Loi khi doc file whitelist: " + e.getMessage());
            }
        }

        // Neu file chua ton tai, nap tu config properties (env) va luu vao file
        if (allowedContainers != null) {
            for (String name : allowedContainers) {
                if (name != null && !name.trim().isEmpty()) {
                    whitelist.add(name.trim());
                }
            }
        }
        saveWhitelistToFile();
    }

    private void saveWhitelistToFile() {
        try {
            File file = whitelistPath.toFile();
            if (file.getParentFile() != null) {
                file.getParentFile().mkdirs();
            }
            List<String> list = new ArrayList<>(whitelist);
            Collections.sort(list);
            Files.write(whitelistPath, list, StandardCharsets.UTF_8);
            System.out.println("Da luu whitelist vao file: " + whitelistPath);
        } catch (IOException e) {
            System.err.println("Loi khi ghi file whitelist: " + e.getMessage());
        }
    }

    public List<String> getWhitelist() {
        List<String> list = new ArrayList<>(whitelist);
        Collections.sort(list);
        return list;
    }

    public boolean isAllowed(String containerName) {
        return isAllowed(DockerSocketDiscovery.DEFAULT_SYSTEM_OWNER, containerName);
    }

    public boolean isAllowed(String owner, String containerName) {
        if (containerName == null || containerName.isBlank()) {
            return false;
        }
        String cleanedName = containerName.trim();
        String normalizedOwner = normalizeOwner(owner);
        if (DockerSocketDiscovery.DEFAULT_SYSTEM_OWNER.equalsIgnoreCase(normalizedOwner)) {
            return whitelist.contains(cleanedName)
                    || whitelist.contains(DockerSocketDiscovery.DEFAULT_SYSTEM_OWNER + ":" + cleanedName);
        }
        return whitelist.contains(normalizedOwner + ":" + cleanedName);
    }

    public void toggleWhitelist(String containerName) {
        toggleWhitelist(DockerSocketDiscovery.DEFAULT_SYSTEM_OWNER, containerName);
    }

    public void toggleWhitelist(String owner, String containerName) {
        if (containerName == null || containerName.isBlank()) {
            return;
        }
        String cleanedName = containerName.trim();
        String normalizedOwner = normalizeOwner(owner);
        if (DockerSocketDiscovery.DEFAULT_SYSTEM_OWNER.equalsIgnoreCase(normalizedOwner)) {
            String scopedKey = DockerSocketDiscovery.DEFAULT_SYSTEM_OWNER + ":" + cleanedName;
            if (whitelist.remove(scopedKey)) {
                saveWhitelistToFile();
                return;
            }
            if (whitelist.contains(cleanedName)) {
                whitelist.remove(cleanedName);
            } else {
                whitelist.add(cleanedName);
            }
        } else {
            String scopedKey = normalizedOwner + ":" + cleanedName;
            if (whitelist.contains(scopedKey)) {
                whitelist.remove(scopedKey);
            } else {
                whitelist.add(scopedKey);
            }
        }
        saveWhitelistToFile();
    }

    public void addToWhitelist(String containerName) {
        if (containerName != null && !containerName.trim().isEmpty()) {
            whitelist.add(containerName.trim());
            saveWhitelistToFile();
        }
    }

    public void removeFromWhitelist(String containerName) {
        if (containerName != null) {
            whitelist.remove(containerName.trim());
            saveWhitelistToFile();
        }
    }

    private String normalizeOwner(String owner) {
        if (owner == null || owner.isBlank()) {
            return DockerSocketDiscovery.DEFAULT_SYSTEM_OWNER;
        }
        return owner.trim();
    }
}
