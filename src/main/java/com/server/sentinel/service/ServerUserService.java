package com.server.sentinel.service;

import com.server.sentinel.model.ContainerInfoDto;
import com.server.sentinel.model.ServerUserDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

@Service
public class ServerUserService {

    private static final Logger log = LoggerFactory.getLogger(ServerUserService.class);

    public static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-z_][a-z0-9_-]{0,31}$");
    public static final Pattern GROUP_PATTERN = Pattern.compile("^[a-z_][a-z0-9_-]{0,31}$");
    public static final Pattern FULLNAME_PATTERN = Pattern.compile("^[^:\\r\\n]{0,100}$");

    public static final Set<String> ALLOWED_SHELLS = Set.of(
            "/bin/bash", "/bin/sh", "/usr/bin/zsh", "/usr/sbin/nologin", "/bin/false"
    );

    public static final Set<String> DELETE_PROTECTED_USERS = Set.of("root", "oleny");

    private final DockerService dockerService;
    private final HostCommandRunner commandRunner;
    private final Path passwdPath;
    private final Path groupPath;
    private final Path lingerDir;
    private final Path rootlessRunDir;
    private final String execMode;

    @Autowired
    public ServerUserService(
            DockerService dockerService,
            HostCommandRunner commandRunner,
            @Value("${sentinel.users.passwd-path:/host/etc/passwd}") String passwdPath,
            @Value("${sentinel.users.group-path:/host/etc/group}") String groupPath,
            @Value("${sentinel.users.linger-dir:/host/var/lib/systemd/linger}") String lingerDir,
            @Value("${sentinel.docker.rootless-run-dir:/run/user}") String rootlessRunDir,
            @Value("${sentinel.users.exec-mode:nsenter}") String execMode
    ) {
        this(
                dockerService,
                commandRunner,
                Path.of(passwdPath),
                Path.of(groupPath),
                Path.of(lingerDir),
                Path.of(rootlessRunDir),
                execMode
        );
    }

    public ServerUserService(
            DockerService dockerService,
            HostCommandRunner commandRunner,
            Path passwdPath,
            Path groupPath,
            Path lingerDir,
            Path rootlessRunDir,
            String execMode
    ) {
        this.dockerService = dockerService;
        this.commandRunner = commandRunner;
        this.passwdPath = passwdPath;
        this.groupPath = groupPath;
        this.lingerDir = lingerDir;
        this.rootlessRunDir = rootlessRunDir;
        this.execMode = execMode != null ? execMode.trim() : "readonly";
    }

    public String getExecMode() {
        return execMode;
    }

    public List<ServerUserDto> listUsers(boolean includeSystem) {
        Map<Integer, String> gidToGroupName = new HashMap<>();
        Map<String, Set<String>> userToGroups = new HashMap<>();
        readGroupFile(gidToGroupName, userToGroups);

        Map<String, Integer> containerCountsByOwner = readContainerCountsByOwner();
        List<RawPasswdEntry> entries = readPasswdEntries();

        List<ServerUserDto> result = new ArrayList<>();
        for (RawPasswdEntry entry : entries) {
            boolean systemUser = isSystemUid(entry.uid());
            if (!includeSystem && systemUser && entry.uid() != 0) {
                continue;
            }

            String primaryGroup = gidToGroupName.getOrDefault(entry.gid(), String.valueOf(entry.gid()));
            Set<String> groupSet = new TreeSet<>();
            groupSet.add(primaryGroup);
            Set<String> supplementary = userToGroups.get(entry.username());
            if (supplementary != null) {
                groupSet.addAll(supplementary);
            }
            List<String> groups = new ArrayList<>(groupSet);

            boolean sudoAccess = entry.uid() == 0 || groups.contains("sudo");
            boolean dockerAccess = entry.uid() == 0 || groups.contains("docker");
            boolean rootlessDocker = hasRootlessSocket(entry.uid());
            boolean lingerEnabled = isLingerEnabled(entry.username());
            int containerCount = entry.uid() == 0
                    ? containerCountsByOwner.getOrDefault("system", 0)
                    : containerCountsByOwner.getOrDefault(entry.username(), 0);
            boolean locked = (!systemUser && entry.uid() != 0) && checkUserLocked(entry.username());

            String roleBadge = resolveRoleBadge(entry.uid(), systemUser, sudoAccess, dockerAccess, rootlessDocker);

            result.add(new ServerUserDto(
                    entry.username(),
                    entry.uid(),
                    entry.gid(),
                    primaryGroup,
                    entry.fullName(),
                    entry.homeDir(),
                    entry.shell(),
                    groups,
                    systemUser,
                    sudoAccess,
                    dockerAccess,
                    rootlessDocker,
                    containerCount,
                    lingerEnabled,
                    locked,
                    roleBadge
            ));
        }

        result.sort(Comparator
                .comparing((ServerUserDto u) -> u.uid() == 0 ? 0 : (u.systemUser() ? 2 : 1))
                .thenComparingInt(ServerUserDto::uid));
        return result;
    }

    public List<String> listGroups() {
        Map<Integer, String> gidToGroupName = new HashMap<>();
        Map<String, Set<String>> userToGroups = new HashMap<>();
        readGroupFile(gidToGroupName, userToGroups);
        List<String> groups = new ArrayList<>(new TreeSet<>(gidToGroupName.values()));
        return groups;
    }

    public void createUser(
            String username,
            String password,
            String fullName,
            String shell,
            List<String> groups,
            boolean createHome,
            boolean enableLinger
    ) {
        requireWritableMode();
        String validUsername = validateUsername(username);
        if (findPasswdEntry(validUsername) != null) {
            throw new IllegalArgumentException("User '" + validUsername + "' da ton tai.");
        }

        String resolvedShell = (shell == null || shell.isBlank()) ? "/bin/bash" : shell.trim();
        if (!ALLOWED_SHELLS.contains(resolvedShell)) {
            throw new IllegalArgumentException("Shell khong duoc phep: " + resolvedShell);
        }

        String cleanedFullName = (fullName == null) ? "" : fullName.trim();
        if (!FULLNAME_PATTERN.matcher(cleanedFullName).matches()) {
            throw new IllegalArgumentException("Ten hien thi khong hop le (khong chua ':', xuong dong, toi da 100 ky tu).");
        }

        List<String> validGroups = validateGroups(groups);
        if (password != null && !password.isEmpty()) {
            validatePassword(password);
        }

        List<String> useraddArgs = new ArrayList<>();
        useraddArgs.add("useradd");
        if (createHome) {
            useraddArgs.add("-m");
        }
        useraddArgs.add("-s");
        useraddArgs.add(resolvedShell);
        if (!cleanedFullName.isEmpty()) {
            useraddArgs.add("-c");
            useraddArgs.add(cleanedFullName);
        }
        if (!validGroups.isEmpty()) {
            useraddArgs.add("-G");
            useraddArgs.add(String.join(",", validGroups));
        }
        useraddArgs.add(validUsername);

        runChecked(useraddArgs, null, "Tao user that bai");

        if (password != null && !password.isEmpty()) {
            runChecked(List.of("chpasswd"), validUsername + ":" + password + "\n", "Dat mat khau that bai");
        }

        if (enableLinger) {
            runChecked(List.of("loginctl", "enable-linger", validUsername), null, "Bat systemd linger that bai");
        }
    }

    public void deleteUser(String username, boolean removeHome) {
        requireWritableMode();
        String validUsername = validateUsername(username);
        RawPasswdEntry entry = requireExistingEntry(validUsername);

        if (DELETE_PROTECTED_USERS.contains(validUsername) || isSystemUid(entry.uid())) {
            throw new IllegalArgumentException("Khong duoc phep xoa tai khoan duoc bao ve: " + validUsername);
        }

        List<String> args = new ArrayList<>();
        args.add("userdel");
        if (removeHome) {
            args.add("-r");
        }
        args.add(validUsername);

        runChecked(args, null, "Xoa user that bai");
    }

    public void setPassword(String username, String newPassword) {
        requireWritableMode();
        String validUsername = validateUsername(username);
        RawPasswdEntry entry = requireExistingEntry(validUsername);
        if (isSystemUid(entry.uid()) && entry.uid() != 0) {
            throw new IllegalArgumentException("Khong duoc phep doi mat khau system user: " + validUsername);
        }
        validatePassword(newPassword);

        runChecked(List.of("chpasswd"), validUsername + ":" + newPassword + "\n", "Doi mat khau that bai");
    }

    public void setLocked(String username, boolean lock) {
        requireWritableMode();
        String validUsername = validateUsername(username);
        RawPasswdEntry entry = requireExistingEntry(validUsername);
        if (entry.uid() == 0 || isSystemUid(entry.uid())) {
            throw new IllegalArgumentException("Khong duoc phep khoa/mo khoa tai khoan duoc bao ve: " + validUsername);
        }

        String flag = lock ? "-L" : "-U";
        runChecked(List.of("usermod", flag, validUsername), null, (lock ? "Khoa" : "Mo khoa") + " user that bai");
    }

    public void updateGroups(String username, List<String> groups) {
        requireWritableMode();
        String validUsername = validateUsername(username);
        RawPasswdEntry entry = requireExistingEntry(validUsername);
        if (entry.uid() == 0 || isSystemUid(entry.uid())) {
            throw new IllegalArgumentException("Khong duoc phep chinh sua nhom cho tai khoan duoc bao ve: " + validUsername);
        }

        List<String> validGroups = validateGroups(groups);
        // Remove primary group from -G supplementary list so usermod stays clean
        Map<Integer, String> gidToGroupName = new HashMap<>();
        readGroupFile(gidToGroupName, new HashMap<>());
        String primaryGroup = gidToGroupName.get(entry.gid());
        List<String> supplementary = new ArrayList<>();
        for (String g : validGroups) {
            if (primaryGroup == null || !g.equals(primaryGroup)) {
                supplementary.add(g);
            }
        }

        runChecked(List.of("usermod", "-G", String.join(",", supplementary), validUsername), null, "Cap nhat nhom that bai");
    }

    public void setLinger(String username, boolean enabled) {
        requireWritableMode();
        String validUsername = validateUsername(username);
        RawPasswdEntry entry = requireExistingEntry(validUsername);
        if (isSystemUid(entry.uid())) {
            throw new IllegalArgumentException("Khong duoc phep thay doi linger cho system user: " + validUsername);
        }

        String action = enabled ? "enable-linger" : "disable-linger";
        runChecked(List.of("loginctl", action, validUsername), null, "Cap nhat systemd linger that bai");
    }

    private void requireWritableMode() {
        if ("readonly".equalsIgnoreCase(execMode)) {
            throw new IllegalStateException("Che do quan ly user dang o readonly. Bat SENTINEL_HOST_USERS_MODE=nsenter de thay doi.");
        }
    }

    private void runChecked(List<String> args, String stdin, String errorPrefix) {
        HostCommandRunner.CommandResult res = commandRunner.run(args, stdin);
        if (!res.isSuccess()) {
            String detail = !res.stderr().isBlank() ? res.stderr() : res.stdout();
            throw new IllegalStateException(errorPrefix + (detail.isBlank() ? "" : ": " + detail));
        }
    }

    private String validateUsername(String username) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Username khong duoc de trong.");
        }
        String trimmed = username.trim();
        if (!USERNAME_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("Username khong hop le (chi dung a-z, 0-9, _, -, bat dau bang chu hoac _, toi da 32 ky tu).");
        }
        return trimmed;
    }

    private List<String> validateGroups(List<String> groups) {
        if (groups == null || groups.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> cleaned = new LinkedHashSet<>();
        for (String g : groups) {
            if (g == null || g.isBlank()) {
                continue;
            }
            String trimmed = g.trim();
            if (!GROUP_PATTERN.matcher(trimmed).matches()) {
                throw new IllegalArgumentException("Ten nhom khong hop le: " + trimmed);
            }
            cleaned.add(trimmed);
        }
        return new ArrayList<>(cleaned);
    }

    private void validatePassword(String password) {
        if (password == null || password.length() < 4) {
            throw new IllegalArgumentException("Mat khau phai co it nhat 4 ky tu.");
        }
        if (password.indexOf('\n') >= 0 || password.indexOf('\r') >= 0 || password.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Mat khau chua ky tu khong hop le.");
        }
    }

    private RawPasswdEntry requireExistingEntry(String username) {
        RawPasswdEntry entry = findPasswdEntry(username);
        if (entry == null) {
            throw new IllegalArgumentException("Khong tim thay user: " + username);
        }
        return entry;
    }

    private RawPasswdEntry findPasswdEntry(String username) {
        return readPasswdEntries().stream()
                .filter(e -> e.username().equals(username))
                .findFirst()
                .orElse(null);
    }

    private boolean isSystemUid(int uid) {
        return uid < 1000 || uid >= 65534;
    }

    private String resolveRoleBadge(int uid, boolean systemUser, boolean sudoAccess, boolean dockerAccess, boolean rootlessDocker) {
        if (uid == 0) {
            return "root";
        }
        if (systemUser) {
            return "system";
        }
        if (sudoAccess) {
            return "admin";
        }
        if (rootlessDocker && !dockerAccess) {
            return "isolated";
        }
        return "standard";
    }

    private boolean hasRootlessSocket(int uid) {
        if (uid < 1000 || rootlessRunDir == null) {
            return false;
        }
        try {
            Path sock = rootlessRunDir.resolve(String.valueOf(uid)).resolve("docker.sock");
            return Files.exists(sock);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isLingerEnabled(String username) {
        if (lingerDir == null) {
            return false;
        }
        try {
            return Files.exists(lingerDir.resolve(username));
        } catch (Exception e) {
            return false;
        }
    }

    private boolean checkUserLocked(String username) {
        if ("readonly".equalsIgnoreCase(execMode)) {
            return false;
        }
        try {
            HostCommandRunner.CommandResult res = commandRunner.run(List.of("passwd", "-S", username), null);
            if (!res.isSuccess() || res.stdout().isBlank()) {
                return false;
            }
            String[] tokens = res.stdout().trim().split("\\s+");
            if (tokens.length >= 2) {
                return "L".equalsIgnoreCase(tokens[1]) || "LK".equalsIgnoreCase(tokens[1]);
            }
        } catch (Exception e) {
            log.debug("Could not inspect lock status for user={}: {}", username, e.getMessage());
        }
        return false;
    }

    private Map<String, Integer> readContainerCountsByOwner() {
        Map<String, Integer> counts = new HashMap<>();
        try {
            List<ContainerInfoDto> containers = dockerService.getAllContainers();
            if (containers != null) {
                for (ContainerInfoDto c : containers) {
                    String owner = c.owner() != null ? c.owner() : "system";
                    counts.merge(owner, 1, Integer::sum);
                }
            }
        } catch (Exception e) {
            log.warn("Could not read container counts for users view: {}", e.getMessage());
        }
        return counts;
    }

    private Path resolveReadableFile(Path primary, Path fallback) {
        if (primary != null && Files.isRegularFile(primary)) {
            return primary;
        }
        if (fallback != null && Files.isRegularFile(fallback)) {
            return fallback;
        }
        return null;
    }

    private List<RawPasswdEntry> readPasswdEntries() {
        Path file = resolveReadableFile(passwdPath, Path.of("/etc/passwd"));
        if (file == null) {
            return Collections.emptyList();
        }
        List<RawPasswdEntry> entries = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line == null || line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split(":", -1);
                if (parts.length < 7) {
                    continue;
                }
                try {
                    String username = parts[0].trim();
                    int uid = Integer.parseInt(parts[2].trim());
                    int gid = Integer.parseInt(parts[3].trim());
                    String gecos = parts[4].trim();
                    String fullName = gecos.contains(",") ? gecos.substring(0, gecos.indexOf(',')).trim() : gecos;
                    String homeDir = parts[5].trim();
                    String shell = parts[6].trim();
                    entries.add(new RawPasswdEntry(username, uid, gid, fullName, homeDir, shell));
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (IOException e) {
            log.warn("Failed to read passwd file [{}]: {}", file, e.getMessage());
        }
        return entries;
    }

    private void readGroupFile(Map<Integer, String> gidToGroupName, Map<String, Set<String>> userToGroups) {
        Path file = resolveReadableFile(groupPath, Path.of("/etc/group"));
        if (file == null) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line == null || line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split(":", -1);
                if (parts.length < 4) {
                    continue;
                }
                String groupName = parts[0].trim();
                try {
                    int gid = Integer.parseInt(parts[2].trim());
                    gidToGroupName.putIfAbsent(gid, groupName);
                } catch (NumberFormatException ignored) {
                    continue;
                }
                String membersField = parts[3].trim();
                if (!membersField.isEmpty()) {
                    for (String member : membersField.split(",")) {
                        String u = member.trim();
                        if (!u.isEmpty()) {
                            userToGroups.computeIfAbsent(u, k -> new TreeSet<>()).add(groupName);
                        }
                    }
                }
            }
        } catch (IOException e) {
            log.warn("Failed to read group file [{}]: {}", file, e.getMessage());
        }
    }

    private record RawPasswdEntry(
            String username,
            int uid,
            int gid,
            String fullName,
            String homeDir,
            String shell
    ) {}
}
