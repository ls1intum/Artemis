package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Fail.fail;

import java.io.File;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.localvc.exception.LocalVCInternalException;
import de.tum.cit.aet.artemis.programming.domain.VcsRepositoryUri;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;

class RepositoryUriTest {

    @Test
    void resolvesRegisteredStaffRepositoriesAcrossBaseUrlChanges() {
        var uri = new LocalVCRepositoryUri("https://new.example/git/ABC/abc-solution.git");
        var scope = new GitRepositoryAccessDTO(1L, 2L, null, null, null, null, null, null, null, null, null, null, null, "https://old.example/old-context/git/ABC/abc-solution.git",
                null);
        assertThat(uri.isBaseRepositoryOf(scope.templateRepositoryUri(), scope.solutionRepositoryUri(), scope.testRepositoryUri())).isTrue();
        assertThat(new LocalVCRepositoryUri("https://new.example/git/ABC/abc-solution2.git").isBaseRepositoryOf(scope.templateRepositoryUri(), scope.solutionRepositoryUri(),
                scope.testRepositoryUri())).isFalse();
        assertThat(new LocalVCRepositoryUri("https://new.example/git/abc/abc-solution.git").isBaseRepositoryOf(scope.templateRepositoryUri(), scope.solutionRepositoryUri(),
                scope.testRepositoryUri())).isFalse();
    }

    @Test
    void testValidUriWithGit() {
        String uriString = "https://artemis.tum.de/git/key/key-repositoryslug.git";

        assertThatCode(() -> {
            LocalVCRepositoryUri uri = new LocalVCRepositoryUri(uriString);

            // Assuming getters are available
            assertThat(uri.getURI()).isEqualTo(new URI(uriString)); // Checks if the URI is set correctly
            assertThat(uri.getProjectKey()).isEqualTo("key"); // Checks if the project key is extracted correctly
            assertThat(uri.getLocalRepositoryPath("test").toString()).isEqualTo("test/key/key-repositoryslug.git"); // Checks if the repository slug is extracted correctly
            assertThat(uri.getRepositoryTypeOrUserName()).isEqualTo("repositoryslug"); // Checks if the repository type or username is parsed correctly
            assertThat(uri.isPracticeRepository()).isFalse(); // Checks the practice repository flag

        }).doesNotThrowAnyException();
    }

    @Test
    void testUriWithoutGit() {
        String uriString = "https://artemis.tum.de/key/key-repositoryslug.git";
        assertThatThrownBy(() -> new LocalVCRepositoryUri(uriString)).isInstanceOf(LocalVCInternalException.class)
                .hasMessageContaining("Invalid Local VC Repository URI: 'git' directory not found in the URI");
    }

    @Test
    void testUriWithInsufficientSegments() {
        String uriString = "https://artemis.tum.de/git/key";
        assertThatThrownBy(() -> new LocalVCRepositoryUri(uriString)).isInstanceOf(LocalVCInternalException.class)
                .hasMessageContaining("URI does not contain enough segments after 'git'");
    }

    @Test
    void testUriRepositorySlugWithoutGitSuffix() {
        String uriString = "https://artemis.tum.de/git/key/key-repositoryslug";
        assertThatThrownBy(() -> new LocalVCRepositoryUri(uriString)).isInstanceOf(LocalVCInternalException.class)
                .hasMessageContaining("Repository slug segment 'key-repositoryslug' does not end with '.git'");
    }

    @Test
    void testLocalRepositoryPath() throws Exception {
        Path repositoryPath = Path.of("/local/path/projectX/projectX-repo/.git");
        URI localVCServerUri = new URI("https://artemis.tum.de");
        LocalVCRepositoryUri uri = new LocalVCRepositoryUri(localVCServerUri, repositoryPath);

        assertThat(uri.getURI().toString()).isEqualTo("https://artemis.tum.de/git/projectX/projectX-repo.git");
        assertThat(uri.getProjectKey()).isEqualTo("projectX");
        assertThat(uri.repositorySlug()).isEqualTo("projectX-repo");
        assertThat(uri.getRepositoryTypeOrUserName()).isEqualTo("repo");
        assertThat(uri.isPracticeRepository()).isFalse();
    }

    @Test
    void testLocalRepositoryPath_practiceExamAttempt() throws Exception {
        String projectKey = "projectX23";
        String repositorySlug = "projectX23-my-repo";
        URI localVCBaseUri = new URI("https://artemis.cit.tum.de");

        LocalVCRepositoryUri uri = new LocalVCRepositoryUri(localVCBaseUri, projectKey, repositorySlug);

        assertThat(uri.getProjectKey()).isEqualTo(projectKey);
        assertThat(uri.getRepositoryTypeOrUserName()).isEqualTo("my-repo");
        assertThat(uri.isPracticeRepository()).isFalse();
        assertThat(uri.getURI().toString()).isEqualTo("https://artemis.cit.tum.de/git/projectX23/projectX23-my-repo.git");
    }

    @Test
    void testRemoteRepositoryPath() throws Exception {
        Path repositoryPath = Path.of("/remote/path/projectY/projectY-repo");
        URI localVCServerUri = new URI("https://artemis.tum.de");
        LocalVCRepositoryUri uri = new LocalVCRepositoryUri(localVCServerUri, repositoryPath);

        assertThat(uri.getURI().toString()).isEqualTo("https://artemis.tum.de/git/projectY/projectY-repo.git");
        assertThat(uri.getProjectKey()).isEqualTo("projectY");
        assertThat(uri.repositorySlug()).isEqualTo("projectY-repo");
        assertThat(uri.getRepositoryTypeOrUserName()).isEqualTo("repo");
        assertThat(uri.isPracticeRepository()).isFalse();
    }

    @Test
    void testInvalidRepositoryPath() {
        Path repositoryPath = Path.of("/invalid/path");
        URI localVCServerUri;
        try {
            localVCServerUri = new URI("https://artemis.tum.de");
            assertThatThrownBy(() -> new LocalVCRepositoryUri(localVCServerUri, repositoryPath)).isInstanceOf(LocalVCInternalException.class)
                    .hasMessageContaining("Invalid project key and repository slug: invalid, path");
        }
        catch (Exception e) {
            fail("Setup of URI failed", e);
        }
    }

    @Test
    void testConstructorWithValidData() throws Exception {
        String projectKey = "projectX";
        String repositorySlug = "my-repo";
        URI localVCBaseUri = new URI("https://artemis.tum.de");

        LocalVCRepositoryUri uri = new LocalVCRepositoryUri(localVCBaseUri, projectKey, repositorySlug);

        assertThat(uri.getProjectKey()).isEqualTo(projectKey);
        assertThat(uri.getRepositoryTypeOrUserName()).isEqualTo(repositorySlug);
        assertThat(uri.isPracticeRepository()).isFalse();
        assertThat(uri.getURI().toString()).isEqualTo("https://artemis.tum.de/git/projectX/my-repo.git");
    }

    @Test
    void testConstructorWithPracticeRepository() throws Exception {
        String projectKey = "projectX";
        String repositorySlug = "projectX-practice-my-repo";
        URI localVCBaseUri = new URI("https://artemis.tum.de");

        LocalVCRepositoryUri uri = new LocalVCRepositoryUri(localVCBaseUri, projectKey, repositorySlug);

        assertThat(uri.getProjectKey()).isEqualTo(projectKey);
        assertThat(uri.getRepositoryTypeOrUserName()).isEqualTo("my-repo");
        assertThat(uri.isPracticeRepository()).isTrue();
        assertThat(uri.getURI().toString()).isEqualTo("https://artemis.tum.de/git/projectX/projectX-practice-my-repo.git");
    }

    @Test
    void testConstructorWithMalformedURI() {
        String malformedBaseUri = "htp://invalid uri";

        assertThatThrownBy(() -> {
            new URI(malformedBaseUri);  // This check is to simulate the situation where URI is incorrect.
        }).isInstanceOf(URISyntaxException.class);
        assertThatThrownBy(() -> {
            new LocalVCRepositoryUri(malformedBaseUri);  // This check is to simulate the situation where URI is incorrect.
        }).isInstanceOf(LocalVCInternalException.class);
    }

    @Test
    void testConstructorWithInvalidURI() {
        String projectKey = "projectX";
        String repositorySlug = "my-repo";
        String malformedBaseUri = "https://invalid-uri.de/h?s=^112";

        assertThatThrownBy(() -> {
            new URI(malformedBaseUri);  // This check is to simulate the situation where URI is incorrect.
            new LocalVCRepositoryUri(new URI(malformedBaseUri), projectKey, repositorySlug);
        }).isInstanceOf(URISyntaxException.class);
    }

    @Test
    void testConstructorWithValidUriString() throws URISyntaxException {
        String uriSpecString = "https://artemistest2.aet.cit.tum.de/FTCSCAGRADING1/ftcscagrading1-username";
        VcsRepositoryUri uri = new VcsRepositoryUri(uriSpecString);
        assertThat(uri.getURI().toString()).isEqualTo(uriSpecString);
    }

    @Test
    void testConstructorWithInvalidUriString() {
        String invalidUriSpecString = "https://malformed-uri.de/h?s=^123";
        assertThatThrownBy(() -> new VcsRepositoryUri(invalidUriSpecString)).isInstanceOf(URISyntaxException.class).hasMessageContaining("Illegal character");
    }

    @Test
    void testConstructorWithFile() {
        File file = Path.of("/path/to/repo").toFile();
        VcsRepositoryUri uri = new VcsRepositoryUri(file);
        assertThat(uri.getURI().toString()).isEqualTo(file.toURI().toString());
    }

    @Test
    void testFolderNameForRepositoryUriWithFileUri() throws URISyntaxException {
        URI fileUri = new URI("file:///path/to/repo/projectName");
        VcsRepositoryUri uri = new VcsRepositoryUri(fileUri.toString());
        assertThat(uri.folderNameForRepositoryUri()).isEqualTo("projectName");
    }

    @Test
    void testFolderNameForRepositoryUriWithHttpUri() throws URISyntaxException {
        URI httpUri = new URI("https://example.com/git/projectName.git");
        VcsRepositoryUri uri = new VcsRepositoryUri(httpUri.toString());
        assertThat(uri.folderNameForRepositoryUri()).isEqualTo("projectName");
    }

    /** The folder name consists of the project key and the slug, whatever the slug contains. */
    @ParameterizedTest
    @CsvSource({ "https://artemis.tum.de/git/ABC/abc-exercise.git, ABC/abc-exercise", "https://artemis.tum.de/git/ABC/abc-scm.git, ABC/abc-scm",
            "https://artemis.tum.de/git/ABC/abc-practice-student1.git, ABC/abc-practice-student1", "https://artemis.tum.de/git/ABC/abc-ge47scm.git, ABC/abc-ge47scm",
            "https://artemis.tum.de/git/SCMKEY/scmkey-exercise.git, SCMKEY/scmkey-exercise", "https://artemis.tum.de/git/ABC/abc-xscmy.git, ABC/abc-xscmy" })
    void testFolderNameForRepositoryUriWithVariousSlugs(String uriString, String expectedFolderName) {
        assertThat(new LocalVCRepositoryUri(uriString).folderNameForRepositoryUri()).isEqualTo(expectedFolderName);
    }

    /** Whatever follows the slug, or precedes the git segment, is not part of the folder name. */
    @ParameterizedTest
    @CsvSource({ "https://artemis.tum.de/git/ABC/abc-exercise.git/.., ABC/abc-exercise", "https://artemis.tum.de/git/ABC/abc-exercise.git/%2e%2e, ABC/abc-exercise",
            "https://artemis.tum.de/git/ABC/abc-exercise.git/extra, ABC/abc-exercise", "https://artemis.tum.de/git/ABC/abc-exercise.git/, ABC/abc-exercise",
            "https://artemis.tum.de/artemis/git/ABC/abc-exercise.git, ABC/abc-exercise" })
    void testFolderNameForRepositoryUriIgnoresFurtherPathSegments(String uriString, String expectedFolderName) {
        assertThat(new LocalVCRepositoryUri(uriString).folderNameForRepositoryUri()).isEqualTo(expectedFolderName);
    }

    @ParameterizedTest
    @ValueSource(strings = { "abc-user.name", "abc-user_name", "abc-user%40example.org", "abc-practice-o%27neil", "abc-tools-v2", "abc-legacy%20material" })
    void resolvesSupportedRepositoryNamesBeneathTheConfiguredProject(String slug) {
        var uri = new LocalVCRepositoryUri("https://former.example/context/git/ABC/" + slug + ".git");
        Path expected = Path.of("ABC", uri.repositorySlug() + ".git");
        assertThat(uri.getRelativeRepositoryPath()).isEqualTo(expected);
        assertThat(uri.getLocalRepositoryPath(Path.of("repositories/./data"))).isEqualTo(Path.of("repositories/data").resolve(expected));
        assertThat(uri.getLocalRepositoryPath(Path.of("."))).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = { "nested/name", "windows\\name", "drive:name" })
    void repositorySlugsMustBeOnePortablePathComponent(String slug) {
        var uri = new LocalVCRepositoryUri(URI.create("https://example.org"), "ABC", slug);
        assertThatThrownBy(uri::folderNameForRepositoryUri).isInstanceOf(LocalVCInternalException.class);
        assertThatThrownBy(uri::getRelativeRepositoryPath).isInstanceOf(LocalVCInternalException.class);
        assertThatThrownBy(() -> uri.getLocalRepositoryPath(Path.of("repositories"))).isInstanceOf(LocalVCInternalException.class);
    }

    @Test
    void validatesTheDecodedRepositoryNameBeforeOpeningAStoredUrl() {
        var uri = new LocalVCRepositoryUri("https://former.example/context/git/ABC/abc-week%3Aone.git");
        assertThatThrownBy(() -> uri.getLocalRepositoryPath(Path.of("repositories"))).isInstanceOf(LocalVCInternalException.class);
    }

    @Test
    void explicitProjectKeysUseTheSameStorageContractAsParsedUrls() {
        var uri = new LocalVCRepositoryUri(URI.create("https://example.org"), "invalid key", "repository");
        assertThatThrownBy(() -> uri.getLocalRepositoryPath(Path.of("repositories"))).isInstanceOf(LocalVCInternalException.class);
    }

    @Test
    void testResolveFolderBelow() {
        Path directory = Path.of("repos");

        assertThat(new LocalVCRepositoryUri(URI.create("https://artemis.tum.de"), "ABC", "abc-exercise").resolveFolderBelow(directory))
                .isEqualTo(Path.of("repos", "ABC", "abc-exercise"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", ".", "..", "ABC/../..", "../outside", "ABC/../../outside", "/outside" })
    void testResolveBelowRejectsFoldersThatAreNotBelowTheDirectory(String folderName) {
        assertThatThrownBy(() -> VcsRepositoryUri.resolveBelow(Path.of("repos"), folderName)).as("the folder name '%s' must be rejected", folderName)
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "https://artemis.tum.de/git/../..x.git", "https://artemis.tum.de/git/./..git" })
    void testAProjectKeyThatIsNotAFolderNameIsRefusedWhenTheUriIsParsed(String uriString) {
        // The project key has to consist of letters and digits, so such an address is refused before it can be resolved to a folder
        assertThatThrownBy(() -> new LocalVCRepositoryUri(uriString)).isInstanceOf(LocalVCInternalException.class).hasMessageContaining("Invalid project key");
    }

    @Test
    void testEqualsAndHashCodeAndToString() throws URISyntaxException {
        URI uri1 = new URI("https://example.com/git/projectName.git");
        URI uri2 = new URI("https://example.com/git/projectName.git");
        VcsRepositoryUri vcsUri1 = new VcsRepositoryUri(uri1.toString());
        VcsRepositoryUri vcsUri2 = new VcsRepositoryUri(uri2.toString());

        assertThat(vcsUri1).isEqualTo(vcsUri2);
        assertThat(vcsUri1.hashCode()).isEqualTo(vcsUri2.hashCode());
        assertThat(vcsUri1.toString()).isEqualTo("https://example.com/git/projectName.git");
    }

    @Test
    void testRepositoryNameWithoutProjectKey() throws URISyntaxException {
        URI uri = new URI("https://example.com/git/GREAT/great-artemis_admin.git");
        VcsRepositoryUri vcsUri = new VcsRepositoryUri(uri.toString());
        assertThat(vcsUri.repositoryNameWithoutProjectKey()).isEqualTo("artemis_admin");
    }

    @Test
    void testRepositorySlug() throws URISyntaxException {
        URI uri = new URI("https://example.com/git/projectName/project-slug.git");
        VcsRepositoryUri vcsUri = new VcsRepositoryUri(uri.toString());
        assertThat(vcsUri.repositorySlug()).isEqualTo("project-slug");
    }

    @Test
    void testRepositoryNameAndProjectKey() throws URISyntaxException {
        URI uri = new URI("https://example.com/git/projectKey/repositorySlug.git");
        VcsRepositoryUri vcsUri = new VcsRepositoryUri(uri.toString());
        assertThat(vcsUri.repositoryNameWithoutProjectKey()).isEqualTo("repositoryslug");  // The result is in lowercase
    }
}
