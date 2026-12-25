package com.server.sentinel.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
public class ProcessHostCommandRunner implements HostCommandRunner {

    private static final int TIMEOUT_SECONDS = 15;
    private static final List<String> NSENTER_PREFIX = List.of(
            "nsenter", "-t", "1", "-m", "-u", "-i", "-n", "-p", "--"
    );

    private final String execMode;

    public ProcessHostCommandRunner(@Value("${sentinel.users.exec-mode:nsenter}") String execMode) {
        this.execMode = execMode != null ? execMode.trim() : "readonly";
    }

    @Override
    public CommandResult run(List<String> hostArgs, String stdinInput) {
        if ("readonly".equalsIgnoreCase(execMode)) {
            return new CommandResult(126, "", "Host user management is running in readonly mode.");
        }
        if (hostArgs == null || hostArgs.isEmpty()) {
            return new CommandResult(2, "", "Command arguments cannot be empty.");
        }

        List<String> cmd = new ArrayList<>();
        if ("nsenter".equalsIgnoreCase(execMode)) {
            cmd.addAll(NSENTER_PREFIX);
        }
        cmd.addAll(hostArgs);

        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            Process process = pb.start();

            if (stdinInput != null) {
                try (OutputStream os = process.getOutputStream()) {
                    os.write(stdinInput.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                } catch (IOException ignored) {
                    // Process may exit early before reading stdin; stderr will report reason
                }
            } else {
                try {
                    process.getOutputStream().close();
                } catch (IOException ignored) {
                }
            }

            ByteArrayOutputStream stdoutBuf = new ByteArrayOutputStream();
            ByteArrayOutputStream stderrBuf = new ByteArrayOutputStream();

            Thread outThread = startStreamReader(process.getInputStream(), stdoutBuf);
            Thread errThread = startStreamReader(process.getErrorStream(), stderrBuf);

            boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                outThread.join(1000);
                errThread.join(1000);
                return new CommandResult(124,
                        stdoutBuf.toString(StandardCharsets.UTF_8),
                        "Command timed out after " + TIMEOUT_SECONDS + " seconds.");
            }

            outThread.join(2000);
            errThread.join(2000);

            return new CommandResult(
                    process.exitValue(),
                    stdoutBuf.toString(StandardCharsets.UTF_8).trim(),
                    stderrBuf.toString(StandardCharsets.UTF_8).trim()
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new CommandResult(130, "", "Command interrupted: " + e.getMessage());
        } catch (Exception e) {
            return new CommandResult(127, "", "Failed to execute host command: " + e.getMessage());
        }
    }

    private Thread startStreamReader(InputStream is, ByteArrayOutputStream buffer) {
        Thread thread = new Thread(() -> {
            try (InputStream in = is) {
                byte[] chunk = new byte[4096];
                int n;
                while ((n = in.read(chunk)) != -1) {
                    if (buffer.size() < 262_144) {
                        buffer.write(chunk, 0, Math.min(n, 262_144 - buffer.size()));
                    }
                }
            } catch (IOException ignored) {
            }
        });
        thread.setDaemon(true);
        thread.start();
        return thread;
    }
}
