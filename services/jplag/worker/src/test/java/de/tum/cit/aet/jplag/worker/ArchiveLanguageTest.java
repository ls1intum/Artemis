package de.tum.cit.aet.jplag.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.jplag.Language;
import de.tum.cit.aet.jplag.AnalysisRejectedException;
import de.tum.cit.aet.jplag.SourceArchive;

class ArchiveLanguageTest {

    @ParameterizedTest
    @CsvSource({ "C,c", "C_PLUS_PLUS,cpp", "C_SHARP,csharp", "GO,go", "JAVA,java", "JAVASCRIPT,javascript", "KOTLIN,kotlin", "PYTHON,python3", "R,rlang", "RUST,rust",
            "SWIFT,swift", "TYPESCRIPT,typescript", "TEXT,text" })
    void sourceArchiveRecognizesExactlyTheInstalledWorkerParserExtensions(String jobLanguage, String parserId) throws AnalysisRejectedException {
        var parser = WorkerAnalysis.language(jobLanguage);
        assertEquals(parserId, parser.getIdentifier());
        assertTrue(ServiceLoader.load(Language.class).stream().anyMatch(provider -> provider.type().equals(parser.getClass())), jobLanguage);
        var expected = parser.fileExtensions().stream().map(extension -> extension.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        assertEquals(expected, Set.copyOf(SourceArchive.fileExtensions(jobLanguage)), jobLanguage);
    }
}
