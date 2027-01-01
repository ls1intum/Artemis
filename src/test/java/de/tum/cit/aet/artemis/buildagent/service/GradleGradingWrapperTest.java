package de.tum.cit.aet.artemis.buildagent.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;

import de.tum.cit.aet.artemis.localvc.service.GitService;

class GradleGradingWrapperTest {

    private static final List<String> WRAPPER_FILES = List.of("gradlew", "gradle/wrapper/gradle-wrapper.properties", "gradle/wrapper/gradle-wrapper.jar");

    @Test
    void checksAllThreeFilesAtTheCheckedOutCommit(@TempDir Path checkout) throws Exception {
        try (var git = Git.init().setDirectory(checkout.toFile()).call()) {
            assertThat(GradleGradingWrapper.detect(checkout)).isNull();
            for (String file : WRAPPER_FILES) {
                Path target = checkout.resolve(file);
                FileUtils.writeByteArrayToFile(target.toFile(), new ClassPathResource("templates/java/test/gradle/projectTemplate/" + file).getContentAsByteArray());
            }
            commit(git);
            assertThat(GradleGradingWrapper.detect(checkout)).isEqualTo(GradleGradingWrapper.GRADLE_9_9_4);

            for (String file : WRAPPER_FILES) {
                Path target = checkout.resolve(file);
                byte[] official = Files.readAllBytes(target);
                FileUtils.writeStringToFile(target.toFile(), "modified", StandardCharsets.UTF_8);
                commit(git);
                assertThat(GradleGradingWrapper.detect(checkout)).as("changed %s", file).isNull();
                FileUtils.writeByteArrayToFile(target.toFile(), official);
                commit(git);
            }
            assertThat(GradleGradingWrapper.detect(checkout)).isEqualTo(GradleGradingWrapper.GRADLE_9_9_4);
            FileUtils.moveFile(checkout.resolve("gradlew").toFile(), checkout.resolve("other-launcher").toFile());
            Files.createSymbolicLink(checkout.resolve("gradlew"), Path.of("other-launcher"));
            commit(git);
            assertThat(GradleGradingWrapper.detect(checkout)).isNull();
        }
    }

    @Test
    void missingOrUnreadableRepositoryUsesColdPath(@TempDir Path checkout) throws Exception {
        assertThat(GradleGradingWrapper.detect(checkout)).isNull();
        Files.createDirectory(checkout.resolve(".git"));
        FileUtils.writeStringToFile(checkout.resolve(".git/HEAD").toFile(), "invalid HEAD", StandardCharsets.UTF_8);
        assertThat(GradleGradingWrapper.detect(checkout)).isNull();
    }

    private static void commit(Git git) throws Exception {
        git.add().addFilepattern(".").call();
        GitService.commit(git).setMessage("Update test wrapper").setAuthor("Test", "test@example.org").setCommitter("Test", "test@example.org").call();
    }
}
