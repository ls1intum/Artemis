import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import de.tum.cit.aet.artemis.buildagent.dto.LocalCITestJobDTO;
import de.tum.cit.aet.artemis.buildagent.service.BuildJobExecutionService;
import de.tum.cit.aet.artemis.buildagent.service.DownloadedDependencyClassifier;
import de.tum.cit.aet.artemis.buildagent.service.parser.TestResultXmlParser;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.localci.service.scaparser.ReportParser;
import de.tum.cit.aet.artemis.localci.service.scaparser.strategy.SwiftLintRuleKinds;
import de.tum.cit.aet.artemis.localci.service.scaparser.strategy.sarif.ClippyCategorizer;

// Compare complete issue and feedback records, including optional fields.
class ReportOracle {
    // TestCaseBase deliberately hides testMessages from the REST API.
    record Test(String name, List<String> testMessages, String testClass) {
        Test(LocalCITestJobDTO t) {
            this(t.name(), t.testMessages(), t.testClass());
        }
    }

    record Tests(List<Test> failedTests, List<Test> successfulTests) {}

    static void categories(Class<?> type, String fieldName, String language) throws ReflectiveOperationException {
        var field = type.getDeclaredField(fieldName);
        field.setAccessible(true);
        var rules = (Map<?, ?>) field.get(null);
        rules.forEach((key, kind) -> System.out.println("category " + language + "/" + key + " " + kind.toString().toLowerCase(Locale.ROOT)));
    }

    static long limit(String name) throws ReflectiveOperationException {
        var field = BuildJobExecutionService.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getLong(null);
    }

    public static void main(String[] args) throws Exception {
        System.out.println("limits " + limit("MAX_RESULT_FILE_BYTES") + " " + limit("MAX_TOTAL_RESULT_BYTES"));
        categories(SwiftLintRuleKinds.class, "KIND_BY_RULE", "swift");
        categories(ClippyCategorizer.class, "RUST_CATEGORY_BY_NAME", "rust");
        categories(ClippyCategorizer.class, "CLIPPY_CATEGORY_BY_NAME", "rust");
        System.out.println("downloads " + JsonObjectMapper.get().writeValueAsString(DownloadedDependencyClassifier.classify(Files.readAllLines(Path.of("testdata/downloads.txt")))));
        for (String file : args) {
            Path path = Path.of(file);
            String content = Files.readString(path);
            Object result;
            if (file.contains("test-results")) {
                var failed = new ArrayList<LocalCITestJobDTO>();
                var passed = new ArrayList<LocalCITestJobDTO>();
                TestResultXmlParser.processTestResultFile(content.replace("\n\t", ""), failed, passed);
                result = new Tests(failed.stream().map(Test::new).toList(), passed.stream().map(Test::new).toList());
            }
            else {
                result = ReportParser.getReport(content, path.getFileName().toString());
            }
            System.out.println("oracle " + JsonObjectMapper.get().writeValueAsString(result));
        }
    }
}
