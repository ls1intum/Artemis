package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Repository;

class PackagedRepositoryVerifierTest {

    @Lazy
    @Repository
    interface VisibleRepository extends org.springframework.data.repository.Repository<Object, Long> {
    }

    interface MissingParent extends org.springframework.data.repository.Repository<Object, Long> {
    }

    @Lazy
    @Repository
    interface IndirectRepository extends MissingParent {
    }

    @Test
    void rejectsMissingParentEvenWhenAnotherRepositoryIsPresent(@TempDir Path classes) throws IOException {
        for (Class<?> type : new Class<?>[] { VisibleRepository.class, IndirectRepository.class }) {
            String name = type.getName().replace('.', '/') + ".class";
            FileUtils.copyURLToFile(type.getResource("/" + name), classes.resolve(name).toFile());
        }
        assertThat(PackagedRepositoryVerifier.scanRepositories(classes, getClass().getClassLoader())).containsExactlyInAnyOrder(VisibleRepository.class.getName(),
                IndirectRepository.class.getName());

        String missing = MissingParent.class.getName().replace('.', '/') + ".class";
        var packaged = new ClassLoader(getClass().getClassLoader()) {

            @Override
            public InputStream getResourceAsStream(String name) {
                return missing.equals(name) ? null : super.getResourceAsStream(name);
            }
        };
        assertThatThrownBy(() -> PackagedRepositoryVerifier.scanRepositories(classes, packaged)).isInstanceOf(IOException.class).hasMessageContaining(missing);
    }
}
