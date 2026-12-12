package de.tum.cit.aet.artemis.buildagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.buildagent.dto.LocalCITestJobDTO;
import de.tum.cit.aet.artemis.buildagent.service.parser.TestResultXmlParser;
import de.tum.cit.aet.artemis.hyperion.runtime.verification.JUnitReportParser;
import de.tum.cit.aet.artemis.hyperion.runtime.verification.JUnitReportParser.TestCaseResult;

class TestResultXmlParserTest {

    private final List<LocalCITestJobDTO> failedTests = new ArrayList<>();

    private final List<LocalCITestJobDTO> successfulTests = new ArrayList<>();

    private final List<TestCaseResult> hyperionFailures = new ArrayList<>();

    private final List<TestCaseResult> hyperionSuccesses = new ArrayList<>();

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void rejectsExternalEntitiesWithoutExposingLocalFiles(boolean hyperion, @TempDir Path directory) throws IOException {
        Path secret = directory.resolve("secret.txt");
        FileUtils.writeStringToFile(secret.toFile(), "private-file-content", StandardCharsets.UTF_8);
        String report = """
                <!DOCTYPE testsuite [<!ENTITY secret SYSTEM "%s">]>
                <testsuite><testcase name="fails"><failure>&secret;</failure></testcase></testsuite>
                """.formatted(secret.toUri());

        assertThatThrownBy(() -> parseWithSelectedParser(hyperion, report)).isInstanceOf(RuntimeException.class).hasMessageNotContaining("private-file-content");
        assertThat(failedTests).isEmpty();
        assertThat(successfulTests).isEmpty();
        assertThat(hyperionFailures).isEmpty();
        assertThat(hyperionSuccesses).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void rejectsMalformedXmlWithoutAppendingPartialResults(boolean hyperion) {
        String report = "<testsuite><testcase name=\"passes\"/><testcase name=\"broken\"></testsuite>";

        assertThatThrownBy(() -> parseWithSelectedParser(hyperion, report)).isInstanceOf(RuntimeException.class);
        assertThat(failedTests).isEmpty();
        assertThat(successfulTests).isEmpty();
        assertThat(hyperionFailures).isEmpty();
        assertThat(hyperionSuccesses).isEmpty();
    }

    private void parseWithSelectedParser(boolean hyperion, String report) throws IOException {
        if (hyperion) {
            new JUnitReportParser(20_000).processTestResultFile(report, hyperionFailures, hyperionSuccesses);
        }
        else {
            TestResultXmlParser.processTestResultFile(report, failedTests, successfulTests);
        }
    }

    @Test
    void localCiAndHyperionAgreeOnNestedJUnitReports() throws IOException {
        String report = """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuites>
                    <testsuite name="first">
                        <testsuite name="nested">
                            <testcase name="passes"/>
                            <testcase name="fails"><failure message="wrong answer"/></testcase>
                            <testcase name="skipped"><skipped/></testcase>
                        </testsuite>
                    </testsuite>
                    <testsuite name="second">
                        <testcase name="errors"><error>broken setup</error></testcase>
                    </testsuite>
                </testsuites>
                """;
        List<TestCaseResult> hyperionFailures = new ArrayList<>();
        List<TestCaseResult> hyperionSuccesses = new ArrayList<>();

        TestResultXmlParser.processTestResultFile(report, failedTests, successfulTests);
        new JUnitReportParser(20_000).processTestResultFile(report, hyperionFailures, hyperionSuccesses);

        assertThat(hyperionFailures).extracting(TestCaseResult::name).containsExactly("first.nested.fails", "second.errors");
        assertThat(hyperionSuccesses).extracting(TestCaseResult::name).containsExactly("first.nested.passes");
        assertThat(failedTests).map(test -> new TestCaseResult(test.name(), test.testMessages())).containsExactlyElementsOf(hyperionFailures);
        assertThat(successfulTests).map(test -> new TestCaseResult(test.name(), test.testMessages())).containsExactlyElementsOf(hyperionSuccesses);
    }

    @Test
    void keepsTheClassOfTestsAndOfClassLevelFailuresIncludingNestedClasses() throws IOException {
        // Gradle and Surefire report an error in @BeforeAll as one failed test with a made-up name, whose classname is the failing class.
        String report = """
                <testsuites>
                    <testsuite name="de.tum.Outer$Inner">
                        <testcase name="innerPasses()" classname="de.tum.Outer$Inner"/>
                    </testsuite>
                    <testsuite name="de.tum.Broken">
                        <testcase name="initializationError" classname="de.tum.Broken"><failure message="boom"/></testcase>
                    </testsuite>
                    <testsuite name="de.tum.Legacy">
                        <testcase name="withoutClass()"/>
                    </testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(report, failedTests, successfulTests);

        assertThat(failedTests).singleElement().satisfies(test -> {
            assertThat(test.testClass()).isEqualTo("de.tum.Broken");
            assertThat(test.testMessages()).containsExactly("boom");
        });
        assertThat(successfulTests).extracting(LocalCITestJobDTO::name, LocalCITestJobDTO::testClass)
                .containsExactly(tuple("de.tum.Outer$Inner.innerPasses()", "de.tum.Outer$Inner"), tuple("de.tum.Legacy.withoutClass()", null));
    }

    @Test
    void keepsTheClassOfAGradleClassLevelFailureWithoutPrefixingTheName() throws IOException {
        // Gradle writes one file per class with the class as the only root suite; an error in @BeforeAll is its made-up "classMethod" test.
        String report = """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuite name="de.tum.Outer$Inner" tests="1" skipped="0" failures="1" errors="0">
                    <testcase name="classMethod" classname="de.tum.Outer$Inner" time="0.002">
                        <failure message="java.lang.IllegalStateException: setup exploded" type="java.lang.IllegalStateException">stack trace</failure>
                    </testcase>
                </testsuite>
                """;

        TestResultXmlParser.processTestResultFile(report, failedTests, successfulTests);

        assertThat(successfulTests).isEmpty();
        assertThat(failedTests).singleElement().satisfies(test -> {
            assertThat(test.name()).isEqualTo("classMethod");
            assertThat(test.testClass()).isEqualTo("de.tum.Outer$Inner");
            assertThat(test.testMessages()).containsExactly("java.lang.IllegalStateException: setup exploded");
        });
    }

    @Test
    void testParseResultXmlInnerText() throws IOException {
        String exampleXml = """
                <testsuite>
                    <testcase name="testBubbleSort()" classname="testpackage.SortingExampleBehaviorTest" time="0.000306">
                         <failure>test `add` failed on ≥ 1 cases:
                (0, 0)
                Your submission raised an error Failure(&quot;TODO add&quot;)</failure>
                     </testcase>
                 </testsuite>
                """;

        TestResultXmlParser.processTestResultFile(exampleXml, failedTests, successfulTests);
        assertThat(failedTests).hasSize(1);
        var test = failedTests.getFirst();
        assertThat(test.name()).isEqualTo("testBubbleSort()");
        assertThat(test.testMessages()).containsExactly("""
                test `add` failed on ≥ 1 cases:
                (0, 0)
                Your submission raised an error Failure("TODO add")""");

    }

    @Test
    void testParseResultXmlMessageAttribute() throws IOException {
        String exampleXml = """
                <testsuite>
                    <testcase name="testBubbleSort()" classname="testpackage.SortingExampleBehaviorTest" time="0.000306">
                        <failure message = "test `add` failed"/>
                    </testcase>
                </testsuite>
                """;

        TestResultXmlParser.processTestResultFile(exampleXml, failedTests, successfulTests);
        assertThat(failedTests).hasSize(1);
        var test = failedTests.getFirst();
        assertThat(test.name()).isEqualTo("testBubbleSort()");
        assertThat(test.testMessages()).containsExactly("test `add` failed");
    }

    @Test
    void testParseResultXmlCData() throws IOException {
        String exampleXml = """
                 <testsuite>
                    <testcase name="testMergeSort()" classname="testpackage.SortingExampleBehaviorTest" time="0.059">
                        <failure type="org.opentest4j.AssertionFailedError"><![CDATA[org.opentest4j.AssertionFailedError: Deine Einreichung enthält keine Ausgabe. (67cac2)]]></failure>
                    </testcase>
                 </testsuite>
                """;

        TestResultXmlParser.processTestResultFile(exampleXml, failedTests, successfulTests);
        assertThat(failedTests).hasSize(1);
        var test = failedTests.getFirst();
        assertThat(test.name()).isEqualTo("testMergeSort()");
        assertThat(failedTests.getFirst().testMessages()).containsExactly("org.opentest4j.AssertionFailedError: Deine Einreichung enthält keine Ausgabe. (67cac2)");
    }

    @Test
    void testSuccessfulTests() throws IOException {
        String exampleXml = """
                <testsuite>
                  <properties/>
                  <testcase name="testMergeSort()" classname="testpackage.SortingExampleBehaviorTest" time="0.029"/>
                  <testcase name="testUseBubbleSortForSmallList()" classname="testpackage.SortingExampleBehaviorTest" time="0.029"/>
                  <testcase name="testBubbleSort()" classname="testpackage.SortingExampleBehaviorTest" time="0.026"/>
                  <testcase name="testUseMergeSortForBigList()" classname="testpackage.SortingExampleBehaviorTest" time="0.027"/>
                </testsuite>
                """;

        TestResultXmlParser.processTestResultFile(exampleXml, failedTests, successfulTests);
        assertThat(failedTests).isEmpty();
        assertThat(successfulTests).hasSize(4);
        assertThat(successfulTests).map(LocalCITestJobDTO::name).containsExactlyInAnyOrder("testMergeSort()", "testUseBubbleSortForSmallList()", "testBubbleSort()",
                "testUseMergeSortForBigList()");
    }

    @Test
    void testWithTestSuitesWrapper() throws Exception {
        String input = """
                <?xml version='1.0' encoding='utf-8'?>
                <testsuites>
                  <testsuite
                      id='0'
                      package='course_avg_grade [hidden]'
                      name='course_avg_grade [hidden]'
                      timestamp='2024-05-18T15:16:31'
                      hostname='e4e8695d4525'
                      tests='12'
                      failures='0'
                      errors='0'
                      time='7.964748'>
                    <properties>
                      <property name='suite_name' value='anon' />
                    </properties>
                    <testcase name='0:remove_by_id' classname='0:remove_by_id' time='0.000754'>
                    </testcase>
                    <testcase name='1:remove_by_id [hidden]' classname='1:remove_by_id [hidden]' time='7.548552'>
                    </testcase>
                    <testcase name='2:count_in_semester' classname='2:count_in_semester' time='0.001188'>
                    </testcase>
                    <testcase name='3:count_in_semester [hidden]' classname='3:count_in_semester [hidden]' time='7.581734'>
                    </testcase>
                    <testcase name='4:student_avg_grade' classname='4:student_avg_grade' time='0.000529'>
                    </testcase>
                    <testcase name='5:student_avg_grade [hidden]' classname='5:student_avg_grade [hidden]' time='7.589047'>
                    </testcase>
                    <testcase name='6:course_avg_grade' classname='6:course_avg_grade' time='0.000501'>
                    </testcase>
                    <testcase name='7:course_avg_grade [hidden]' classname='7:course_avg_grade [hidden]' time='7.861614'>
                    </testcase>
                    <testcase name='8:remove_by_id' classname='8:remove_by_id' time='0.000438'>
                    </testcase>
                    <testcase name='9:count_in_semester' classname='9:count_in_semester' time='0.000433'>
                    </testcase>
                    <testcase name='10:student_avg_grade' classname='10:student_avg_grade' time='0.000414'>
                    </testcase>
                    <testcase name='11:course_avg_grade' classname='11:course_avg_grade' time='0.000377'>
                    </testcase>
                    <system-err />
                  </testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);
        assertThat(failedTests).isEmpty();
        assertThat(successfulTests).isNotEmpty().hasSize(12);
    }

    @Test
    void testSkippedTest() throws IOException {
        String input = """
                <testsuite>
                    <testcase name="testBubbleSort()" classname="testpackage.SortingExampleBehaviorTest" time="0.000306">
                        <skipped message="This test was skipped."/>
                    </testcase>
                </testsuite>
                """;

        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);
        assertThat(failedTests).isEmpty();
        assertThat(successfulTests).isEmpty();
    }

    @Test
    void testOutputInvalidXMLCharacters() throws IOException {
        String input = """
                <?xml version='1.0' encoding='us-ascii'?>
                <testsuites>
                <testsuite name="GBS-Tester-1.36">
                <testcase name="CompileLinkedList" time="1.90495">
                <failure message="Build for directory ../assignment/build failed. Returncode is 2.">Build for directory ../assignment/build failed. Returncode is 2.
                ======================stdout======================
                [ 50%] [32mBuilding CXX object CMakeFiles/linked-list-iterator-test.dir/linked-list-iterator-test.cpp.o[0m


                ======================stderr======================
                /var/tmp/testing-dir/tests/linked-list-iterator-test.cpp:52:5: error: &#8216;linked_list&#8217; was not declared in this scope
                   52 |     linked_list&lt;TestType&gt; list;
                      |     ^~~~~~~~~~~
                /var/tmp/testing-dir/tests/linked-list-iterator-test.cpp:52:25: error: expected primary-expression before &#8216;&gt;&#8217; token
                   52 |     linked_list&lt;TestType&gt; list;
                      |                         ^
                </failure></testcase></testsuite></testsuites>
                """;
        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);
        assertThat(successfulTests).isEmpty();
        assertThat(failedTests).hasSize(1);
        var test = failedTests.getFirst();
        assertThat(test.name()).isEqualTo("CompileLinkedList");
        assertThat(test.testMessages().getFirst()).isEqualTo("Build for directory ../assignment/build failed. Returncode is 2.");
    }

    @Test
    void testEmptyTestMessage() throws IOException {
        String input = """
                <testsuites>
                    <testsuite package="mwe-package" id="0" name="mwe-suite-name" timestamp="2024-08-09T12:34:56"
                    hostname="localhost" tests="1" failures="1" errors="0" time="0">
                        <properties></properties>
                            <testcase name="mwe-name" classname="mwe-class" time="0">
                                <failure type="empty"></failure>
                        </testcase>
                    </testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);
        assertThat(failedTests).hasSize(1);
        var test = failedTests.getFirst();
        assertThat(test.name()).isEqualTo("mwe-name");
        assertThat(test.testMessages()).hasSize(1).contains("");
    }

    @Test
    void testNestedTestsuite() throws IOException {
        String input = """
                <?xml version="1.0" encoding="UTF-8" standalone="no"?>
                <testsuites errors="0" failures="0" tests="12" time="0.013">
                    <testsuite name="Tests" tests="12">
                        <testsuite name="Properties" tests="9">
                            <testsuite name="Checked by SmallCheck" tests="6">
                                <testcase classname="Tests.Properties.Checked by SmallCheck" name="Testing filtering in A" time="0.004"/>
                                <testcase classname="Tests.Properties.Checked by SmallCheck" name="Testing mapping in A" time="0.000"/>
                                <testcase classname="Tests.Properties.Checked by SmallCheck" name="Testing filtering in B" time="0.003"/>
                                <testcase classname="Tests.Properties.Checked by SmallCheck" name="Testing mapping in B" time="0.000"/>
                                <testcase classname="Tests.Properties.Checked by SmallCheck" name="Testing filtering in C" time="0.001"/>
                                <testcase classname="Tests.Properties.Checked by SmallCheck" name="Testing mapping in C" time="0.000"/>
                            </testsuite>
                            <testsuite name="Checked by QuickCheck" tests="3">
                                <testcase classname="Tests.Properties.Checked by QuickCheck" name="Testing A against sample solution" time="0.001"/>
                                <testcase classname="Tests.Properties.Checked by QuickCheck" name="Testing B against sample solution" time="0.001"/>
                                <testcase classname="Tests.Properties.Checked by QuickCheck" name="Testing C against sample solution" time="0.001"/>
                            </testsuite>
                        </testsuite>
                        <testsuite name="Unit Tests" tests="3">
                            <testcase classname="Tests.Unit Tests" name="Testing selectAndReflectA (0,0) []" time="0.000"/>
                            <testcase classname="Tests.Unit Tests" name="Testing selectAndReflectB (0,1) [(0,0)]" time="0.000"/>
                            <testcase classname="Tests.Unit Tests" name="Testing selectAndReflectC (0,1) [(-1,-1)]" time="0.000"/>
                        </testsuite>
                    </testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);

        // @formatter:off
        assertThat(successfulTests).extracting(LocalCITestJobDTO::name).containsExactlyInAnyOrder(
            "Properties.Checked by SmallCheck.Testing filtering in A",
                "Properties.Checked by SmallCheck.Testing mapping in A",
                "Properties.Checked by SmallCheck.Testing filtering in B",
                "Properties.Checked by SmallCheck.Testing mapping in B",
                "Properties.Checked by SmallCheck.Testing filtering in C",
                "Properties.Checked by SmallCheck.Testing mapping in C",
                "Properties.Checked by QuickCheck.Testing A against sample solution",
                "Properties.Checked by QuickCheck.Testing B against sample solution",
                "Properties.Checked by QuickCheck.Testing C against sample solution",
                "Unit Tests.Testing selectAndReflectA (0,0) []",
                "Unit Tests.Testing selectAndReflectB (0,1) [(0,0)]",
                "Unit Tests.Testing selectAndReflectC (0,1) [(-1,-1)]");
        // @formatter:on
        assertThat(failedTests).isEmpty();
    }

    @Test
    void testMultipleTestsuite() throws IOException {
        String input = """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuites>
                    <testsuite name="SuiteA" tests="3">
                        <testcase name="Test1"/>
                        <testcase name="Test2"/>
                        <testcase name="Test3"/>
                    </testsuite>
                    <testsuite name="SuiteB" tests="3">
                        <testcase name="Test1"/>
                        <testcase name="Test2"/>
                        <testcase name="Test3"/>
                    </testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);

        // @formatter:off
        assertThat(successfulTests).extracting(LocalCITestJobDTO::name).containsExactlyInAnyOrder(
            "SuiteA.Test1",
                "SuiteA.Test2",
                "SuiteA.Test3",
                "SuiteB.Test1",
                "SuiteB.Test2",
                "SuiteB.Test3");
        // @formatter:on
        assertThat(failedTests).isEmpty();
    }

    @Test
    void testNestedTestsuiteMissingNames() throws IOException {
        String input = """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuites>
                    <testsuite>
                        <testsuite>
                            <testsuite>
                                <testcase name="Test1"/>
                                <testcase name="Test2"/>
                                <testcase name="Test3"/>
                            </testsuite>
                        </testsuite>
                    </testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);

        assertThat(successfulTests).extracting(LocalCITestJobDTO::name).containsExactlyInAnyOrder("Test1", "Test2", "Test3");
        assertThat(failedTests).isEmpty();
    }

    @Test
    void testXmlProlog() throws IOException {
        String input = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!-- comment describing <testsuites> -->
                <!DOCTYPE testsuites>
                <testsuites>
                    <testsuite>
                        <testcase name="Test"/>
                    </testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);

        assertThat(successfulTests).singleElement().extracting(LocalCITestJobDTO::name).isEqualTo("Test");
        assertThat(failedTests).isEmpty();
    }

    @Test
    void testRootTestsuiteNameIgnored() throws IOException {
        String input = """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuite name="ignored">
                    <testsuite name="Suite">
                        <testcase name="Test"/>
                    </testsuite>
                </testsuite>
                """;

        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);

        assertThat(successfulTests).singleElement().extracting(LocalCITestJobDTO::name).isEqualTo("Suite.Test");
        assertThat(failedTests).isEmpty();
    }

    @Test
    void testSingleTopLevelTestsuiteNameIgnored() throws IOException {
        String input = """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuites>
                    <testsuite name="ignored">
                        <testsuite name="Suite">
                            <testcase name="Test"/>
                        </testsuite>
                    </testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);

        assertThat(successfulTests).singleElement().extracting(LocalCITestJobDTO::name).isEqualTo("Suite.Test");
        assertThat(failedTests).isEmpty();
    }

    @Test
    void testMixedNestedTestsuiteTestcase() throws IOException {
        String input = """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuites>
                    <testsuite>
                        <testcase name="Test"/>
                        <testsuite name="Suite">
                            <testcase name="Test"/>
                        </testsuite>
                    </testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(input, failedTests, successfulTests);

        assertThat(successfulTests).extracting(LocalCITestJobDTO::name).containsExactlyInAnyOrder("Test", "Suite.Test");
        assertThat(failedTests).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void keepsTestcasesThatFollowANestedTestsuite(boolean hyperion) throws IOException {
        // Layout written by tasty-ant-xml for testGroup "Tests" [testCase "first", testGroup "Group" [...], testCase "last"]
        String report = """
                <?xml version="1.0" encoding="UTF-8"?>
                <testsuites tests="4" failures="1" errors="0">
                    <testsuite name="Tests" tests="4">
                        <testcase name="first"/>
                        <testsuite name="Group" tests="2">
                            <testcase name="inner passes"/>
                            <testcase name="inner fails"><failure message="expected 1"/></testcase>
                        </testsuite>
                        <testcase name="last"/>
                    </testsuite>
                </testsuites>
                """;

        parseWithSelectedParser(hyperion, report);

        if (hyperion) {
            assertThat(hyperionSuccesses).extracting(TestCaseResult::name).containsExactlyInAnyOrder("first", "Group.inner passes", "last");
            assertThat(hyperionFailures).extracting(TestCaseResult::name).containsExactly("Group.inner fails");
        }
        else {
            assertThat(successfulTests).extracting(LocalCITestJobDTO::name).containsExactlyInAnyOrder("first", "Group.inner passes", "last");
            assertThat(failedTests).extracting(LocalCITestJobDTO::name).containsExactly("Group.inner fails");
        }
    }

    @Test
    void keepsNestedTestsuitesThatAreSeparatedByTestcases() throws IOException {
        String report = """
                <testsuites>
                    <testsuite name="Tests">
                        <testsuite name="A"><testcase name="a"/></testsuite>
                        <testcase name="between"><failure message="boom"/></testcase>
                        <testsuite name="B"><testcase name="b"/></testsuite>
                        <testsuite name="C"><testcase name="c"/></testsuite>
                    </testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(report, failedTests, successfulTests);

        assertThat(successfulTests).extracting(LocalCITestJobDTO::name).containsExactlyInAnyOrder("A.a", "B.b", "C.c");
        assertThat(failedTests).extracting(LocalCITestJobDTO::name, LocalCITestJobDTO::testMessages).containsExactly(tuple("between", List.of("boom")));
    }

    @Test
    void keepsTopLevelTestsuitesThatAreSeparatedByOtherElements() throws IOException {
        String report = """
                <testsuites>
                    <testsuite name="A"><testcase name="a"/></testsuite>
                    <properties><property name="seed" value="1"/></properties>
                    <testsuite name="B"><testcase name="b"/></testsuite>
                </testsuites>
                """;

        TestResultXmlParser.processTestResultFile(report, failedTests, successfulTests);

        assertThat(successfulTests).extracting(LocalCITestJobDTO::name).containsExactlyInAnyOrder("A.a", "B.b");
        assertThat(failedTests).isEmpty();
    }
}
