package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.repository.Repository;

class PackagedRepositoryVerifierTest {

    interface VisibleRepository extends Repository<Object, Long> {
    }

    interface MissingParent extends Repository<Object, Long> {
    }

    interface IndirectRepository extends MissingParent {
    }

    @Test
    void rejectsMissingParentEvenWhenAnotherRepositoryIsPresent(@TempDir Path classes) throws IOException {
        for (Class<?> type : new Class<?>[] { VisibleRepository.class, IndirectRepository.class }) {
            String name = type.getName().replace('.', '/') + ".class";
            Path file = classes.resolve(name);
            Files.createDirectories(file.getParent());
            try (InputStream source = type.getResourceAsStream("/" + name)) {
                Files.copy(source, file);
            }
        }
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
