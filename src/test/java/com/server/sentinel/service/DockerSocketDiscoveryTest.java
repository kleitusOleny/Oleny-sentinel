package com.server.sentinel.service;

import com.server.sentinel.model.DockerSocketEndpoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DockerSocketDiscoveryTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesExplicitConfiguredSockets() throws IOException {
        Path passwd = tempDir.resolve("passwd");
        Files.writeString(passwd, "root:x:0:0:root:/root:/bin/bash\nsideadmin:x:1003:1003::/home/sideadmin:/bin/bash\n", StandardCharsets.UTF_8);

        DockerSocketDiscovery discovery = new DockerSocketDiscovery(
                "system=unix:///var/run/docker.sock,sideadmin=unix:///run/user/1003/docker.sock",
                false,
                tempDir.resolve("run-user"),
                passwd,
                false
        );

        List<DockerSocketEndpoint> endpoints = discovery.discoverEndpoints();
        assertEquals(2, endpoints.size());

        DockerSocketEndpoint system = endpoints.get(0);
        assertEquals("system", system.owner());
        assertEquals("/var/run/docker.sock", system.socketPath());
        assertEquals("unix:///var/run/docker.sock", system.dockerHost());
        assertFalse(system.rootless());
        assertNull(system.uid());

        DockerSocketEndpoint sideadmin = endpoints.get(1);
        assertEquals("sideadmin", sideadmin.owner());
        assertEquals("/run/user/1003/docker.sock", sideadmin.socketPath());
        assertEquals("unix:///run/user/1003/docker.sock", sideadmin.dockerHost());
        assertTrue(sideadmin.rootless());
        assertEquals(1003, sideadmin.uid());
    }

    @Test
    void discoversRootlessSocketsAndMapsUidViaPasswd() throws IOException {
        Path runUser = tempDir.resolve("run-user");
        Path uid1003 = runUser.resolve("1003");
        Files.createDirectories(uid1003);
        Files.createFile(uid1003.resolve("docker.sock"));

        // Non-numeric folder and folder without docker.sock should be ignored
        Path ignoredNonNumeric = runUser.resolve("not-a-uid");
        Files.createDirectories(ignoredNonNumeric);
        Files.createFile(ignoredNonNumeric.resolve("docker.sock"));
        Files.createDirectories(runUser.resolve("1004"));

        Path passwd = tempDir.resolve("passwd");
        Files.writeString(passwd,
                "root:x:0:0:root:/root:/bin/bash\n" +
                        "remoteadmin:x:1001:1001::/home/remoteadmin:/bin/bash\n" +
                        "sideadmin:x:1003:1003::/home/sideadmin:/bin/bash\n",
                StandardCharsets.UTF_8);

        DockerSocketDiscovery discovery = new DockerSocketDiscovery(
                "",
                true,
                runUser,
                passwd,
                false
        );

        List<DockerSocketEndpoint> endpoints = discovery.discoverEndpoints();
        assertEquals(2, endpoints.size());
        assertEquals("system", endpoints.get(0).owner());

        DockerSocketEndpoint discovered = endpoints.get(1);
        assertEquals("sideadmin", discovered.owner());
        assertTrue(discovered.rootless());
        assertEquals(1003, discovered.uid());
        assertTrue(discovered.socketPath().endsWith("/1003/docker.sock"));
        assertTrue(discovered.dockerHost().startsWith("unix://"));
    }

    @Test
    void fallsBackToUidOwnerWhenMissingFromPasswd() throws IOException {
        Path runUser = tempDir.resolve("run-user");
        Path uid2005 = runUser.resolve("2005");
        Files.createDirectories(uid2005);
        Files.createFile(uid2005.resolve("docker.sock"));

        Path passwd = tempDir.resolve("passwd");
        Files.writeString(passwd, "root:x:0:0:root:/root:/bin/bash\n", StandardCharsets.UTF_8);

        DockerSocketDiscovery discovery = new DockerSocketDiscovery(
                "",
                true,
                runUser,
                passwd,
                false
        );

        List<DockerSocketEndpoint> endpoints = discovery.discoverEndpoints();
        assertEquals(2, endpoints.size());
        assertEquals("uid-2005", endpoints.get(1).owner());
        assertEquals(2005, endpoints.get(1).uid());
    }

    @Test
    void deduplicatesExplicitAndDiscoveredSockets() throws IOException {
        Path runUser = tempDir.resolve("run-user");
        Path uid1003 = runUser.resolve("1003");
        Files.createDirectories(uid1003);
        Path sock = uid1003.resolve("docker.sock");
        Files.createFile(sock);

        String explicitPath = sock.toString().replace('\\', '/');
        DockerSocketDiscovery discovery = new DockerSocketDiscovery(
                "custom-side=unix://" + explicitPath,
                true,
                runUser,
                tempDir.resolve("missing-passwd"),
                false
        );

        List<DockerSocketEndpoint> endpoints = discovery.discoverEndpoints();
        assertEquals(2, endpoints.size());
        assertEquals("custom-side", endpoints.get(0).owner());
        assertEquals("system", endpoints.get(1).owner());
    }
}
