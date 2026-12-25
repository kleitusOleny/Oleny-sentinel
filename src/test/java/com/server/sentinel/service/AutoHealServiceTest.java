package com.server.sentinel.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AutoHealServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void legacyPlainNameAppliesOnlyToSystemOwner() {
        AutoHealService service = new AutoHealService(List.of("nginx"), tempDir.resolve("whitelist.txt"));

        assertTrue(service.isAllowed("nginx"));
        assertTrue(service.isAllowed("system", "nginx"));
        assertFalse(service.isAllowed("sideadmin", "nginx"));
    }

    @Test
    void scopedEntryAppliesOnlyToMatchingOwner() {
        AutoHealService service = new AutoHealService(List.of(), tempDir.resolve("whitelist.txt"));

        service.toggleWhitelist("sideadmin", "nginx");

        assertTrue(service.isAllowed("sideadmin", "nginx"));
        assertFalse(service.isAllowed("system", "nginx"));
        assertTrue(service.getWhitelist().contains("sideadmin:nginx"));

        service.toggleWhitelist("sideadmin", "nginx");
        assertFalse(service.isAllowed("sideadmin", "nginx"));
    }
}
