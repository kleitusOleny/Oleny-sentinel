package com.server.sentinel.service;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.ExecCreateCmd;
import com.github.dockerjava.api.command.ExecCreateCmdResponse;
import com.github.dockerjava.api.command.ExecStartCmd;
import com.github.dockerjava.api.command.InspectContainerCmd;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.command.ListContainersCmd;
import com.github.dockerjava.api.command.LogContainerCmd;
import com.github.dockerjava.api.command.RemoveContainerCmd;
import com.github.dockerjava.api.command.RestartContainerCmd;
import com.github.dockerjava.api.command.StartContainerCmd;
import com.github.dockerjava.api.command.StopContainerCmd;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.StreamType;
import com.server.sentinel.model.ContainerInfoDto;
import com.server.sentinel.model.DockerSocketEndpoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DockerServiceMultiSocketTest {

    private DockerSocketEndpoint systemEndpoint;
    private DockerSocketEndpoint sideadminEndpoint;
    private DockerClient systemClient;
    private DockerClient sideadminClient;
    private DockerClientRegistry registry;
    private DockerService dockerService;

    @BeforeEach
    void setUp() {
        systemEndpoint = new DockerSocketEndpoint("system", "/var/run/docker.sock", "unix:///var/run/docker.sock", false, null);
        sideadminEndpoint = new DockerSocketEndpoint("sideadmin", "/run/user/1003/docker.sock", "unix:///run/user/1003/docker.sock", true, 1003);

        systemClient = mock(DockerClient.class);
        sideadminClient = mock(DockerClient.class);
        registry = mock(DockerClientRegistry.class);

        when(registry.getEndpoints()).thenReturn(List.of(systemEndpoint, sideadminEndpoint));
        when(registry.findEndpointByOwner("system")).thenReturn(Optional.of(systemEndpoint));
        when(registry.findEndpointByOwner("sideadmin")).thenReturn(Optional.of(sideadminEndpoint));
        when(registry.getClient(systemEndpoint)).thenReturn(systemClient);
        when(registry.getClient(sideadminEndpoint)).thenReturn(sideadminClient);

        dockerService = new DockerService(registry);
    }

    private Container mockContainer(String id, String name, String image, String state, String status) {
        Container c = mock(Container.class);
        when(c.getId()).thenReturn(id);
        when(c.getNames()).thenReturn(new String[]{"/" + name});
        when(c.getImage()).thenReturn(image);
        when(c.getState()).thenReturn(state);
        when(c.getStatus()).thenReturn(status);
        return c;
    }

    private void stubList(DockerClient client, List<Container> containers) {
        ListContainersCmd cmd = mock(ListContainersCmd.class);
        when(client.listContainersCmd()).thenReturn(cmd);
        when(cmd.withShowAll(true)).thenReturn(cmd);
        when(cmd.exec()).thenReturn(containers);
    }

    @Test
    void aggregatesContainersAcrossSystemAndRootlessSockets() {
        stubList(systemClient, List.of(mockContainer("sys-111111", "nginx", "nginx:latest", "running", "Up 2 hours")));
        stubList(sideadminClient, List.of(mockContainer("side-222222", "nginx", "nginx:alpine", "exited", "Exited (0)")));

        List<ContainerInfoDto> all = dockerService.getAllContainers();
        assertEquals(2, all.size());

        ContainerInfoDto sys = all.get(0);
        assertEquals("system", sys.owner());
        assertEquals("system", sys.dockerContext());
        assertEquals("/var/run/docker.sock", sys.socketPath());
        assertFalse(sys.rootless());
        assertEquals("system:sys-111111", sys.containerKey());

        ContainerInfoDto side = all.get(1);
        assertEquals("sideadmin", side.owner());
        assertEquals("sideadmin", side.dockerContext());
        assertEquals("/run/user/1003/docker.sock", side.socketPath());
        assertTrue(side.rootless());
        assertEquals("sideadmin:side-222222", side.containerKey());
    }

    @Test
    void isolatesErrorsWhenOneSocketIsUnreachable() {
        stubList(systemClient, List.of(mockContainer("sys-111111", "sentinel", "sentinel:1", "running", "Up 1 hour")));

        ListContainersCmd failingCmd = mock(ListContainersCmd.class);
        when(sideadminClient.listContainersCmd()).thenReturn(failingCmd);
        when(failingCmd.withShowAll(true)).thenReturn(failingCmd);
        when(failingCmd.exec()).thenThrow(new RuntimeException("Permission denied"));

        List<ContainerInfoDto> all = dockerService.getAllContainers();
        assertEquals(1, all.size());
        assertEquals("system", all.get(0).owner());
        assertEquals("sentinel", all.get(0).name());
    }

    @Test
    void routesLifecycleActionsToMatchingSocket() {
        StartContainerCmd startCmd = mock(StartContainerCmd.class);
        when(sideadminClient.startContainerCmd("side-222222")).thenReturn(startCmd);

        StopContainerCmd stopCmd = mock(StopContainerCmd.class);
        when(sideadminClient.stopContainerCmd("side-222222")).thenReturn(stopCmd);

        RestartContainerCmd restartCmd = mock(RestartContainerCmd.class);
        when(sideadminClient.restartContainerCmd("side-222222")).thenReturn(restartCmd);

        RemoveContainerCmd removeCmd = mock(RemoveContainerCmd.class);
        when(sideadminClient.removeContainerCmd("side-222222")).thenReturn(removeCmd);
        when(removeCmd.withForce(true)).thenReturn(removeCmd);

        dockerService.startContainer("side-222222", "sideadmin");
        dockerService.stopContainer("side-222222", "sideadmin");
        dockerService.restartContainer("side-222222", "sideadmin");
        dockerService.removeContainer("side-222222", "sideadmin", true);

        verify(sideadminClient).startContainerCmd("side-222222");
        verify(sideadminClient).stopContainerCmd("side-222222");
        verify(sideadminClient).restartContainerCmd("side-222222");
        verify(sideadminClient).removeContainerCmd("side-222222");
        verify(systemClient, never()).startContainerCmd(anyString());
        verify(systemClient, never()).stopContainerCmd(anyString());
        verify(systemClient, never()).restartContainerCmd(anyString());
        verify(systemClient, never()).removeContainerCmd(anyString());
    }

    @Test
    void disambiguatesDuplicateNamesByOwnerAndRejectsAmbiguousWithoutOwner() {
        stubList(systemClient, List.of(mockContainer("sys-111111", "app", "app:1", "running", "Up")));
        stubList(sideadminClient, List.of(mockContainer("side-222222", "app", "app:1", "running", "Up")));

        assertThrows(IllegalArgumentException.class, () -> dockerService.resolveTarget("app", null));

        DockerService.ResolvedTarget resolved = dockerService.resolveTarget("app", "sideadmin");
        assertEquals("sideadmin", resolved.endpoint().owner());
        assertEquals("app", resolved.containerId());

        DockerService.ResolvedTarget viaKey = dockerService.resolveTarget("sideadmin:side-222222", null);
        assertEquals("sideadmin", viaKey.endpoint().owner());
        assertEquals("side-222222", viaKey.containerId());
    }

    @Test
    @SuppressWarnings("unchecked")
    void routesLogsInspectAndExecToTargetSocket() throws Exception {
        // Logs
        LogContainerCmd logCmd = mock(LogContainerCmd.class);
        when(sideadminClient.logContainerCmd("side-222222")).thenReturn(logCmd);
        when(logCmd.withStdOut(true)).thenReturn(logCmd);
        when(logCmd.withStdErr(true)).thenReturn(logCmd);
        when(logCmd.withTail(anyInt())).thenReturn(logCmd);
        when(logCmd.exec(any(ResultCallback.Adapter.class))).thenAnswer(invocation -> {
            ResultCallback.Adapter<Frame> cb = invocation.getArgument(0);
            cb.onNext(new Frame(StreamType.STDOUT, "hello rootless\n".getBytes(StandardCharsets.UTF_8)));
            return cb;
        });

        String logs = dockerService.getContainerLogs("side-222222", "sideadmin", 50);
        assertTrue(logs.contains("hello rootless"));
        verify(systemClient, never()).logContainerCmd(anyString());

        // Inspect
        InspectContainerCmd inspectCmd = mock(InspectContainerCmd.class);
        InspectContainerResponse inspectResp = mock(InspectContainerResponse.class);
        when(inspectResp.getId()).thenReturn("side-222222");
        when(inspectResp.getName()).thenReturn("/my-side-app");
        when(sideadminClient.inspectContainerCmd("side-222222")).thenReturn(inspectCmd);
        when(inspectCmd.exec()).thenReturn(inspectResp);

        Map<String, Object> inspected = dockerService.inspectContainer("side-222222", "sideadmin");
        assertEquals("sideadmin", inspected.get("owner"));
        assertEquals("/run/user/1003/docker.sock", inspected.get("socketPath"));
        assertEquals("my-side-app", inspected.get("name"));

        // Exec
        ExecCreateCmd execCreateCmd = mock(ExecCreateCmd.class);
        ExecCreateCmdResponse execCreateResp = mock(ExecCreateCmdResponse.class);
        ExecStartCmd execStartCmd = mock(ExecStartCmd.class);
        when(execCreateResp.getId()).thenReturn("exec-1");
        when(sideadminClient.execCreateCmd("side-222222")).thenReturn(execCreateCmd);
        when(execCreateCmd.withAttachStdout(anyBoolean())).thenReturn(execCreateCmd);
        when(execCreateCmd.withAttachStderr(anyBoolean())).thenReturn(execCreateCmd);
        when(execCreateCmd.withCmd(any(String[].class))).thenReturn(execCreateCmd);
        when(execCreateCmd.exec()).thenReturn(execCreateResp);
        when(sideadminClient.execStartCmd("exec-1")).thenReturn(execStartCmd);
        when(execStartCmd.exec(any(ResultCallback.Adapter.class))).thenAnswer(invocation -> {
            ResultCallback.Adapter<Frame> cb = invocation.getArgument(0);
            cb.onNext(new Frame(StreamType.STDOUT, "ok\n".getBytes(StandardCharsets.UTF_8)));
            ResultCallback.Adapter<Frame> spyCb = spy(cb);
            doReturn(true).when(spyCb).awaitCompletion(anyLong(), any());
            return spyCb;
        });

        Map<String, Object> execResult = dockerService.execInContainer("side-222222", "sideadmin", "echo ok");
        assertEquals("success", execResult.get("status"));
        assertEquals("sideadmin", execResult.get("owner"));
        assertTrue(String.valueOf(execResult.get("output")).contains("ok"));
        verify(systemClient, never()).execCreateCmd(anyString());
    }
}
