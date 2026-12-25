package com.server.sentinel.service;

import java.util.List;

/**
 * Safe abstraction for executing host user-management commands without invoking a shell.
 */
public interface HostCommandRunner {

    record CommandResult(int exitCode, String stdout, String stderr) {
        public boolean isSuccess() {
            return exitCode == 0;
        }
    }

    CommandResult run(List<String> hostArgs, String stdinInput);
}
