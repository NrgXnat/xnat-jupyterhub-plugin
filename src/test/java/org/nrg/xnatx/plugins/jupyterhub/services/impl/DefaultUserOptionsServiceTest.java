package org.nrg.xnatx.plugins.jupyterhub.services.impl;

import org.apache.commons.lang3.StringUtils;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.nrg.xdat.om.XnatProjectdata;
import org.nrg.xdat.om.base.BaseXnatProjectdata;
import org.nrg.xdat.entities.AliasToken;
import org.nrg.xdat.preferences.SiteConfigPreferences;
import org.nrg.xdat.services.AliasTokenService;
import org.nrg.xft.security.UserI;
import org.nrg.xnat.utils.FileUtils;
import org.nrg.xnat.compute.models.*;
import org.nrg.xnatx.plugins.jupyterhub.config.DefaultUserOptionsServiceConfig;
import org.nrg.xnatx.plugins.jupyterhub.models.XnatToken;
import org.nrg.xnatx.plugins.jupyterhub.models.docker.TaskTemplate;
import org.nrg.xnatx.plugins.jupyterhub.preferences.JupyterHubPreferences;
import org.nrg.xnatx.plugins.jupyterhub.utils.PermissionsHelper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.Matchers.contains;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(classes = DefaultUserOptionsServiceConfig.class)
public class DefaultUserOptionsServiceTest {

    @Autowired private DefaultUserOptionsService userOptionsService;
    @Autowired private JupyterHubPreferences mockJupyterHubPreferences;
    @Autowired private PermissionsHelper mockPermissionsHelper;
    @Autowired private SiteConfigPreferences mockSiteConfigPreferences;
    @Autowired private AliasTokenService mockAliasTokenService;

    @Rule public TemporaryFolder archive = new TemporaryFolder();

    @After
    public void after() {
        Mockito.reset(
                mockJupyterHubPreferences,
                mockPermissionsHelper,
                mockSiteConfigPreferences,
                mockAliasTokenService
        );
    }

    @Test
    public void testPathTranslationArchive() {
        // Setup mocks
        when(mockJupyterHubPreferences.getPathTranslationArchivePrefix()).thenReturn("/data/xnat/archive");
        when(mockJupyterHubPreferences.getPathTranslationArchiveDockerPrefix()).thenReturn("/docker/data/xnat/archive");
        when(mockJupyterHubPreferences.getPathTranslationWorkspacePrefix()).thenReturn("/data/xnat/workspaces");
        when(mockJupyterHubPreferences.getPathTranslationWorkspaceDockerPrefix()).thenReturn("/docker/data/xnat/workspaces");

        // Test archive path translation
        String translated = userOptionsService.translateArchivePath("/data/xnat/archive/Project1");

        // Verify archive path translation
        assertThat(translated, is(("/docker/data/xnat/archive/Project1")));
    }

    @Test
    public void testPathTranslationWorkspace() {
        // Setup mocks
        when(mockJupyterHubPreferences.getPathTranslationArchivePrefix()).thenReturn("/data/xnat/archive");
        when(mockJupyterHubPreferences.getPathTranslationArchiveDockerPrefix()).thenReturn("/docker/data/xnat/archive");
        when(mockJupyterHubPreferences.getPathTranslationWorkspacePrefix()).thenReturn("/data/xnat/workspaces");
        when(mockJupyterHubPreferences.getPathTranslationWorkspaceDockerPrefix()).thenReturn("/docker/data/xnat/workspaces");

        // Test workspace path translation
        String translated = userOptionsService.translateWorkspacePath("/data/xnat/workspaces/users/andy");

        // Verify workspace path translation
        assertThat(translated, is(("/docker/data/xnat/workspaces/users/andy")));
    }

    @Test
    public void testToReadOnlyMounts() {
        when(mockJupyterHubPreferences.getPathTranslationArchivePrefix()).thenReturn("/data/xnat/archive");
        when(mockJupyterHubPreferences.getPathTranslationArchiveDockerPrefix()).thenReturn(".");

        final Map<String, String> paths = new HashMap<>();
        paths.put("/data/projects/ProjectB/resources", "/data/xnat/archive/ProjectB/resources");
        paths.put("/data/projects/ProjectA/experiments", "/data/xnat/archive/ProjectA/arc001");

        final List<org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount> mounts = userOptionsService.toReadOnlyMounts(paths);

        assertThat(mounts, contains(
                org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount.builder().source("./ProjectA/arc001").target("/data/projects/ProjectA/experiments").type("bind").readOnly(true).build(),
                org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount.builder().source("./ProjectB/resources").target("/data/projects/ProjectB/resources").type("bind").readOnly(true).build()));
    }

    @Test
    public void testPutProjectMountsMakesLinksForEachSharedProject() throws Exception {
        final List<org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount> mounts = putProjectMountsWithSharedData("");

        assertThat(mounts, contains(
                org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount.builder().source("./SHARED.PROJECT.DATA.STORAGE.DIRECTORY/jupyter-mounts/andy/_default/ProjectA").target("/data/projects/ProjectA").type("bind").readOnly(true).build(),
                org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount.builder().source("./SHARED.PROJECT.DATA.STORAGE.DIRECTORY/jupyter-mounts/andy/_default/ProjectB").target("/data/projects/ProjectB").type("bind").readOnly(true).build()));
    }

    @Test
    public void testPutProjectMountsReusesExistingLinks() throws Exception {
        Files.createDirectories(archive.getRoot().toPath().resolve("SHARED.PROJECT.DATA.STORAGE.DIRECTORY/jupyter-mounts/andy/gpu/ProjectA"));

        final List<org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount> mounts = putProjectMountsWithSharedData("gpu");

        assertThat(mounts, contains(
                org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount.builder().source("./SHARED.PROJECT.DATA.STORAGE.DIRECTORY/jupyter-mounts/andy/gpu/ProjectA").target("/data/projects/ProjectA").type("bind").readOnly(true).build(),
                org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount.builder().source("./SHARED.PROJECT.DATA.STORAGE.DIRECTORY/jupyter-mounts/andy/gpu/ProjectB").target("/data/projects/ProjectB").type("bind").readOnly(true).build()));
    }

    private List<org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount> putProjectMountsWithSharedData(final String servername) throws Exception {
        final String archivePath = archive.getRoot().getAbsolutePath();
        when(mockSiteConfigPreferences.getArchivePath()).thenReturn(archivePath);
        when(mockJupyterHubPreferences.getPathTranslationArchivePrefix()).thenReturn(archivePath);
        when(mockJupyterHubPreferences.getPathTranslationArchiveDockerPrefix()).thenReturn(".");

        final UserI user = mock(UserI.class);
        when(user.getUsername()).thenReturn("andy");
        when(mockPermissionsHelper.getReadableProjects(user)).thenReturn(Arrays.asList("ProjectA", "ProjectB"));

        final Map<Path, Path> sharedPaths = Collections.singletonMap(
                Paths.get(archivePath, "Other/arc001/Session1/SCANS/1/file.dcm"),
                Paths.get("experiments/Session1/SCANS/1/file.dcm"));
        final Path linksRoot = Paths.get(archivePath, "SHARED.PROJECT.DATA.STORAGE.DIRECTORY");
        final Path existingProjectA = linksRoot.resolve(Paths.get("jupyter-mounts", "andy", servername.isEmpty() ? "_default" : servername, "ProjectA"));
        final boolean reusesProjectA = Files.isDirectory(existingProjectA);

        try (MockedStatic<BaseXnatProjectdata> projects = mockStatic(BaseXnatProjectdata.class);
             MockedStatic<FileUtils> fileUtils = mockStatic(FileUtils.class)) {
            projects.when(() -> BaseXnatProjectdata.getXnatProjectdatasById(any(), eq(user), anyBoolean())).thenReturn(mock(XnatProjectdata.class));
            fileUtils.when(() -> FileUtils.getAllSharedPaths(any(), eq(user), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean())).thenReturn(sharedPaths);
            fileUtils.when(() -> FileUtils.createDirectoryForSharedData(eq(sharedPaths), any(Path.class), isNull()))
                     .thenAnswer(invocation -> linksRoot.resolve(invocation.<Path>getArgument(1)));

            final List<org.nrg.xnatx.plugins.jupyterhub.models.docker.Mount> mounts = userOptionsService.putProjectMounts(user, servername);

            fileUtils.verify(() -> FileUtils.removeCombinedFolder(any()), never());
            fileUtils.verify(() -> FileUtils.createDirectoryForSharedData(any(), eq(linksRoot.relativize(existingProjectA)), any()), times(reusesProjectA ? 0 : 1));
            fileUtils.verify(() -> FileUtils.getAllSharedPaths(eq("ProjectA"), any(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean()), times(reusesProjectA ? 0 : 1));
            return mounts;
        }
    }

    @Test
    public void testRemoveProjectMounts() throws Exception {
        final UserI user = mock(UserI.class);
        when(user.getUsername()).thenReturn("andy");

        try (MockedStatic<FileUtils> fileUtils = mockStatic(FileUtils.class)) {
            userOptionsService.removeProjectMounts(user, "");
            userOptionsService.removeProjectMounts(user, "gpu");

            fileUtils.verify(() -> FileUtils.removeCombinedFolder(Paths.get("jupyter-mounts", "andy", "_default")));
            fileUtils.verify(() -> FileUtils.removeCombinedFolder(Paths.get("jupyter-mounts", "andy", "gpu")));
        }
    }

    @Test
    public void testToTaskTemplate() {
        // Setup hardware
        Hardware hardware1 = Hardware.builder()
                .name("Small")
                .cpuReservation(2.0)
                .cpuLimit(4.0)
                .memoryReservation("4G")
                .memoryLimit("8G")
                .build();

        // Setup hardware constraints
        Constraint hardwareConstraint1 = Constraint.builder()
                .key("node.hardware")
                .operator(Constraint.Operator.IN)
                .values(new HashSet<>(Collections.singletonList("gpu")))
                .build();

        Constraint hardwareConstraint2 = Constraint.builder()
                .key("node.labels")
                .operator(Constraint.Operator.NOT_IN)
                .values(new HashSet<>(Collections.singletonList("special")))
                .build();

        hardware1.setConstraints(Arrays.asList(hardwareConstraint1, hardwareConstraint2));

        // Setup hardware environment variables
        EnvironmentVariable hardwareEnvironmentVariable1 = new EnvironmentVariable("MATLAB_LICENSE_FILE", "12345@myserver");
        EnvironmentVariable hardwareEnvironmentVariable2 = new EnvironmentVariable("NVIDIA_VISIBLE_DEVICES", "all");

        hardware1.setEnvironmentVariables(Arrays.asList(hardwareEnvironmentVariable1, hardwareEnvironmentVariable2));

        // Setup hardware generic resources
        GenericResource hardwareGenericResource1 = new GenericResource("nvidia.com/gpu", "2");
        GenericResource hardwareGenericResource2 = new GenericResource("fpga.com/fpga", "1");

        hardware1.setGenericResources(Arrays.asList(hardwareGenericResource1, hardwareGenericResource2));

        // Setup Mount
        Mount mount1 = Mount.builder()
                .localPath("/data/xnat/archive/Project1")
                .containerPath("/data/xnat/archive/Project1")
                .readOnly(true)
                .build();

        Mount mount2 = Mount.builder()
                .localPath("/data/xnat/workspaces/users/andy")
                .containerPath("/workspaces/users/andy")
                .readOnly(false)
                .build();

        // Setup first compute environment
        ComputeEnvironment computeEnvironment1 = ComputeEnvironment.builder()
                .name("Jupyter Datascience Notebook")
                .image("jupyter/datascience-notebook:hub-3.0.0")
                .environmentVariables(Collections.singletonList(new EnvironmentVariable("COMPUTE_ENV", "1")))
                .mounts(Arrays.asList(mount1, mount2))
                .build();

        Constraint constraint1 = Constraint.builder()
                .key("node.role")
                .operator(Constraint.Operator.IN)
                .values(new HashSet<>(Arrays.asList("worker")))
                .build();

        Constraint constraint2 = Constraint.builder()
                .key("node.labels.project")
                .operator(Constraint.Operator.IN)
                .values(new HashSet<>(Arrays.asList("ProjectA", "ProjectB")))
                .build();

        Constraint constraint3 = Constraint.builder()
                .key("node.instance.type")
                .operator(Constraint.Operator.NOT_IN)
                .values(new HashSet<>(Arrays.asList("spot", "demand")))
                .build();

        // Now create the job template
        JobTemplate template = JobTemplate.builder()
                .computeEnvironment(computeEnvironment1)
                .hardware(hardware1)
                .constraints(Arrays.asList(constraint1, constraint2, constraint3))
                .build();

        // Run the test
        TaskTemplate result = userOptionsService.toTaskTemplate(template);

        // Verify the results
        assertEquals(computeEnvironment1.getImage(), result.getContainerSpec().getImage());

        // Verify the environment variables from the hardware and compute environment are merged
        Map<String, String> expectedEnv = new HashMap<>();
        expectedEnv.put("COMPUTE_ENV", "1");
        expectedEnv.put("MATLAB_LICENSE_FILE", "12345@myserver");
        expectedEnv.put("NVIDIA_VISIBLE_DEVICES", "all");
        assertEquals(expectedEnv, result.getContainerSpec().getEnv());

        // Verify the mounts from the hardware and compute environment are merged
        assertEquals(2, result.getContainerSpec().getMounts().size());
        assertEquals("/data/xnat/archive/Project1", result.getContainerSpec().getMounts().get(0).getSource());
        assertEquals("/data/xnat/archive/Project1", result.getContainerSpec().getMounts().get(0).getTarget());
        assertEquals(true, result.getContainerSpec().getMounts().get(0).isReadOnly());
        assertEquals("/data/xnat/workspaces/users/andy", result.getContainerSpec().getMounts().get(1).getSource());
        assertEquals("/workspaces/users/andy", result.getContainerSpec().getMounts().get(1).getTarget());
        assertEquals(false, result.getContainerSpec().getMounts().get(1).isReadOnly());

        // Check resources
        assertEquals(hardware1.getCpuLimit(), result.getResources().getCpuLimit());
        assertEquals(hardware1.getCpuReservation(), result.getResources().getCpuReservation());
        assertEquals(hardware1.getMemoryLimit(), result.getResources().getMemLimit());
        assertEquals(hardware1.getMemoryReservation(), result.getResources().getMemReservation());
        assertEquals(2, result.getResources().getGenericResources().size());
        assertTrue(result.getResources().getGenericResources().entrySet().stream().anyMatch(e -> e.getKey().equals("nvidia.com/gpu") && e.getValue().equals("2")));
        assertTrue(result.getResources().getGenericResources().entrySet().stream().anyMatch(e -> e.getKey().equals("fpga.com/fpga") && e.getValue().equals("1")));

        // Check constraints
        assertEquals(7, result.getPlacement().getConstraints().size());
        assertTrue(result.getPlacement()
                           .getConstraints().stream()
                           .map(StringUtils::deleteWhitespace)
                           .anyMatch(c -> c.equals("node.role==worker")));
        assertTrue(result.getPlacement()
                            .getConstraints().stream()
                            .map(StringUtils::deleteWhitespace)
                            .anyMatch(c -> c.equals("node.labels.project==ProjectA")));
        assertTrue(result.getPlacement()
                            .getConstraints().stream()
                            .map(StringUtils::deleteWhitespace)
                            .anyMatch(c -> c.equals("node.labels.project==ProjectB")));
        assertTrue(result.getPlacement()
                            .getConstraints().stream()
                            .map(StringUtils::deleteWhitespace)
                            .anyMatch(c -> c.equals("node.instance.type!=spot")));
        assertTrue(result.getPlacement()
                            .getConstraints().stream()
                            .map(StringUtils::deleteWhitespace)
                            .anyMatch(c -> c.equals("node.instance.type!=demand")));
        assertTrue(result.getPlacement()
                            .getConstraints().stream()
                            .map(StringUtils::deleteWhitespace)
                            .anyMatch(c -> c.equals("node.hardware==gpu")));
        assertTrue(result.getPlacement()
                            .getConstraints().stream()
                            .map(StringUtils::deleteWhitespace)
                            .anyMatch(c -> c.equals("node.labels!=special")));
    }




    @Test
    public void testXnatTokenExpiresAfterTheRequestedTime() {
        final UserI user = mock(UserI.class);
        when(mockSiteConfigPreferences.getAliasTokenTimeout()).thenReturn("2 days");
        when(mockAliasTokenService.issueTokenForUser(eq(user), eq(false), isNull(), eq(8 * 3600L))).thenReturn(token("alias-1"));

        final XnatToken token = userOptionsService.issueXnatToken(user, 8 * 3600L);

        assertEquals("alias-1", token.getAlias());
        assertEquals("secret", token.getSecret());
        assertEquals("2026-12-24T12:00:00Z", token.getExpires());
    }

    @Test
    public void testXnatTokenNeverOutlivesTheSiteTimeout() {
        final UserI user = mock(UserI.class);
        when(mockSiteConfigPreferences.getAliasTokenTimeout()).thenReturn("2 days");
        when(mockAliasTokenService.issueTokenForUser(any(UserI.class), anyBoolean(), isNull(), any(Long.class))).thenReturn(token("alias-2"));

        userOptionsService.issueXnatToken(user, 7 * 86400L);

        Mockito.verify(mockAliasTokenService).issueTokenForUser(eq(user), eq(false), isNull(), eq(2 * 86400L));
    }

    private static AliasToken token(final String alias) {
        final AliasToken token = new AliasToken();
        token.setAlias(alias);
        token.setSecret("secret");
        token.setEstimatedExpirationTime(Date.from(java.time.Instant.parse("2026-12-24T12:00:00Z")));
        return token;
    }
}
