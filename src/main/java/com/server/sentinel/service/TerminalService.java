package com.server.sentinel.service;

import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
public class TerminalService {

    private final DockerService dockerService;

    public TerminalService(DockerService dockerService) {
        this.dockerService = dockerService;
    }

    public Map<String, Object> executeCommand(String command, String target, String containerId) {
        return executeCommand(command, target, containerId, null);
    }

    public Map<String, Object> executeCommand(String command, String target, String containerId, String owner) {
        Map<String, Object> result = new HashMap<>();
        if (command == null || command.trim().isEmpty()) {
            result.put("status", "error");
            result.put("message", "Command cannot be empty");
            result.put("output", "");
            result.put("exitCode", -1);
            return result;
        }

        command = command.trim();

        if ("container".equalsIgnoreCase(target) && containerId != null && !containerId.trim().isEmpty()) {
            return dockerService.execInContainer(containerId, owner, command);
        } else {
            return executeOnHost(command);
        }
    }

    private Map<String, Object> executeOnHost(String command) {
        Map<String, Object> result = new HashMap<>();
        StringBuilder output = new StringBuilder();
        try {
            String os = System.getProperty("os.name").toLowerCase();
            ProcessBuilder pb;
            if (os.contains("win")) {
                pb = new ProcessBuilder("cmd.exe", "/c", command);
            } else {
                pb = new ProcessBuilder("/bin/sh", "-c", command);
            }
            pb.redirectErrorStream(true);

            Process process = pb.start();
            boolean finished = process.waitFor(15, TimeUnit.SECONDS);

            if (!finished) {
                process.destroyForcibly();
                result.put("status", "timeout");
                result.put("message", "Command timed out after 15 seconds");
                result.put("output", "Command execution timed out after 15 seconds.");
                result.put("exitCode", 124);
                return result;
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                int lineCount = 0;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                    lineCount++;
                    if (lineCount > 1000) {
                        output.append("\n... [Output truncated after 1000 lines] ...\n");
                        break;
                    }
                }
            }

            int exitCode = process.exitValue();
            result.put("status", exitCode == 0 ? "success" : "failed");
            result.put("output", output.toString());
            result.put("exitCode", exitCode);
            return result;
        } catch (Exception e) {
            result.put("status", "error");
            result.put("message", e.getMessage());
            result.put("output", "Execution error: " + e.getMessage());
            result.put("exitCode", -1);
            return result;
        }
    }
}
