package com.server.sentinel.service;

import com.server.sentinel.model.ContainerInfoDto;
import com.server.sentinel.model.ServerUserDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class ServerUserServiceTest {

    @TempDir
    Path tempDir;

    private Path passwdFile;
    private Path groupFile;
    private Path lingerDir;
    private Path runUserDir;
    private DockerService dockerService;
    private HostCommandRunner runner;
    private ServerUserService service;

    @BeforeEach
    void setUp() throws IOException {
        passwdFile = tempDir.resolve("passwd");
        groupFile = tempDir.resolve("group");
        lingerDir = tempDir.resolve("linger");
        runUserDir = tempDir.resolve("run-user");

        Files.createDirectories(lingerDir);
        Files.createDirectories(runUserDir.resolve("1003"));
        Files.createFile(runUserDir.resolve("1003").resolve("docker.sock"));
        Files.createFile(lingerDir.resolve("sideadmin"));
        Files.createFile(lingerDir.resolve("remoteadmin"));

        Files.writeString(passwdFile, String.join("\n",
                "root:x:0:0:root:/root:/bin/bash",
                "sshd:x:124:65534::/run/sshd:/usr/sbin/nologin",
                "oleny:x:1000:1000:Oleny:/home/oleny:/bin/bash",
                "remoteadmin:x:1001:1001:,,,:/home/remoteadmin:/bin/bash",
                "steam:x:1002:1002::/home/steam:/bin/sh",
                "sideadmin:x:1003:1003:Vinh,2,,:/home/sideadmin:/bin/bash"
        ) + "\n", StandardCharsets.UTF_8);

        Files.writeString(groupFile, String.join("\n",
                "root:x:0:",
                "sudo:x:27:oleny,remoteadmin",
                "users:x:100:oleny,remoteadmin,sideadmin",
                "docker:x:126:oleny,remoteadmin",
                "playit:x:984:remoteadmin",
                "oleny:x:1000:",
                "remoteadmin:x:1001:",
                "steam:x:1002:",
                "sideadmin:x:1003:"
        ) + "\n", StandardCharsets.UTF_8);

        dockerService = mock(DockerService.class);
        when(dockerService.getAllContainers()).thenReturn(List.of(
                new ContainerInfoDto("sys-1", new String[]{"/nginx"}, "nginx", "nginx", "img", "", 0L, "running", "Up",
                        "system", "system", "/var/run/docker.sock", false, "system:sys-1"),
                new ContainerInfoDto("side-1", new String[]{"/status"}, "status", "status", "img", "", 0L, "running", "Up",
                        "sideadmin", "sideadmin", "/run/user/1003/docker.sock", true, "sideadmin:side-1")
        ));

        runner = mock(HostCommandRunner.class);
        when(runner.run(anyList(), any())).thenAnswer(inv -> {
            List<String> args = inv.getArgument(0);
            if (!args.isEmpty() && "passwd".equals(args.get(0))) {
                return new HostCommandRunner.CommandResult(0, args.get(2) + " " + ("steam".equals(args.get(2)) ? "L" : "P") + " 01/01/2026", "");
            }
            return new HostCommandRunner.CommandResult(0, "", "");
        });

        service = new ServerUserService(dockerService, runner, passwdFile, groupFile, lingerDir, runUserDir, "nsenter");
    }

    @Test
    void listsHumanUsersWithRoleBadgesLingerRootlessAndLockStatus() {
        List<ServerUserDto> users = service.listUsers(false);
        assertEquals(5, users.size()); // root + 4 human users (sshd excluded)

        ServerUserDto root = users.stream().filter(u -> u.username().equals("root")).findFirst().orElseThrow();
        assertEquals("root", root.roleBadge());
        assertEquals(1, root.containerCount());

        ServerUserDto oleny = users.stream().filter(u -> u.username().equals("oleny")).findFirst().orElseThrow();
        assertEquals("admin", oleny.roleBadge());
        assertTrue(oleny.sudoAccess());
        assertTrue(oleny.dockerAccess());
        assertFalse(oleny.locked());

        ServerUserDto sideadmin = users.stream().filter(u -> u.username().equals("sideadmin")).findFirst().orElseThrow();
        assertEquals("isolated", sideadmin.roleBadge());
        assertFalse(sideadmin.sudoAccess());
        assertFalse(sideadmin.dockerAccess());
        assertTrue(sideadmin.rootlessDocker());
        assertTrue(sideadmin.lingerEnabled());
        assertEquals(1, sideadmin.containerCount());

        ServerUserDto steam = users.stream().filter(u -> u.username().equals("steam")).findFirst().orElseThrow();
        assertTrue(steam.locked());

        List<ServerUserDto> withSystem = service.listUsers(true);
        assertEquals(6, withSystem.size());
    }

    @Test
    void validatesUsernamesAndProtectsCriticalAccounts() {
        assertThrows(IllegalArgumentException.class,
                () -> service.createUser("bad;rm -rf /", "secret", "", "/bin/bash", List.of(), true, false));
        assertThrows(IllegalArgumentException.class,
                () -> service.createUser("devuser", "secret", "", "/bin/evil", List.of(), true, false));
        assertThrows(IllegalArgumentException.class,
                () -> service.createUser("devuser", "secret", "", "/bin/bash", List.of("bad$grp"), true, false));

        assertThrows(IllegalArgumentException.class, () -> service.deleteUser("root", false));
        assertThrows(IllegalArgumentException.class, () -> service.deleteUser("oleny", false));
        assertThrows(IllegalArgumentException.class, () -> service.deleteUser("sshd", false));
        assertThrows(IllegalArgumentException.class, () -> service.setLocked("root", true));
        assertThrows(IllegalArgumentException.class, () -> service.updateGroups("root", List.of("users")));
    }

    @Test
    void executesCreateLockGroupsAndDeleteCommandsSafely() {
        service.createUser("newdev", "pass1234", "New Dev", "/bin/bash", List.of("users", "playit"), true, true);
        verify(runner).run(List.of("useradd", "-m", "-s", "/bin/bash", "-c", "New Dev", "-G", "users,playit", "newdev"), null);
        verify(runner).run(List.of("chpasswd"), "newdev:pass1234\n");
        verify(runner).run(List.of("loginctl", "enable-linger", "newdev"), null);

        service.setLocked("sideadmin", true);
        verify(runner).run(List.of("usermod", "-L", "sideadmin"), null);

        service.updateGroups("sideadmin", List.of("sideadmin", "users", "playit"));
        verify(runner).run(List.of("usermod", "-G", "users,playit", "sideadmin"), null);

        service.deleteUser("sideadmin", true);
        verify(runner).run(List.of("userdel", "-r", "sideadmin"), null);
    }
}
