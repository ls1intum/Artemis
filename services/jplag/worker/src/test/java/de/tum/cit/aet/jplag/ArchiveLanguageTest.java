package de.tum.cit.aet.jplag;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;

import org.junit.jupiter.api.Test;

import de.jplag.Language;

class ArchiveLanguageTest {

    @Test
    void sourceArchiveRecognizesTheSameExtensionsAsTheInstalledParsers() {
        var ids = Map.of("cpp", "C_PLUS_PLUS", "csharp", "C_SHARP", "python3", "PYTHON", "rlang", "R");
        var parsers = ServiceLoader.load(Language.class).stream().map(ServiceLoader.Provider::get).toList();
        var extensions = parsers.stream().flatMap(language -> language.fileExtensions().stream()).distinct().toList();
        for (var parser : parsers) {
            var id = parser.getIdentifier();
            var jobLanguage = ids.getOrDefault(id, id.toUpperCase(Locale.ROOT));
            List<String> expected = parser.fileExtensions();
            for (var extension : extensions) {
                assertEquals(expected.stream().anyMatch(extension::equalsIgnoreCase), SourceArchive.readsFile(jobLanguage, "input" + extension), id + extension);
            }
            assertEquals(false, SourceArchive.readsFile(jobLanguage, "notes.unrecognized"), id);
        }
    }
}
