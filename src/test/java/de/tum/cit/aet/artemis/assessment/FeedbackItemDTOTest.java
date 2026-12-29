package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.TestCaseFeedback;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * Checks what {@link FeedbackItemDTO#filterForStudents} hides from students.
 */
class FeedbackItemDTOTest {

    private static final long ALWAYS_ID = 1L;

    private static final long AFTER_DUE_DATE_ID = 2L;

    private static final long NEVER_ID = 3L;

    @Test
    void shouldHideOnlyInvisibleStoredFeedbackAfterTheDueDate() {
        List<FeedbackItemDTO> visibleItems = FeedbackItemDTO.filterForStudents(storedItemsOfEveryVisibility(), false, new TextExercise());

        assertThat(visibleItems).extracting(FeedbackItemDTO::id).containsExactlyInAnyOrder(ALWAYS_ID, AFTER_DUE_DATE_ID);
    }

    @Test
    void shouldHideInvisibleAndHeldBackStoredFeedbackBeforeTheDueDate() {
        List<FeedbackItemDTO> visibleItems = FeedbackItemDTO.filterForStudents(storedItemsOfEveryVisibility(), true, new TextExercise());

        assertThat(visibleItems).extracting(FeedbackItemDTO::id).containsExactly(ALWAYS_ID);
    }

    @Test
    void shouldHideOnlyFeedbackOfInvisibleTestCasesAfterTheDueDate() {
        List<FeedbackItemDTO> visibleItems = FeedbackItemDTO.filterForStudents(testCaseItemsOfEveryVisibility(), false, programmingExercise(true));

        assertThat(visibleItems).extracting(FeedbackItemDTO::id).containsExactly(-ALWAYS_ID, -AFTER_DUE_DATE_ID);
    }

    @Test
    void shouldHideFeedbackOfInvisibleAndHeldBackTestCasesBeforeTheDueDate() {
        List<FeedbackItemDTO> visibleItems = FeedbackItemDTO.filterForStudents(testCaseItemsOfEveryVisibility(), true, programmingExercise(true));

        assertThat(visibleItems).extracting(FeedbackItemDTO::id).containsExactly(-ALWAYS_ID);
    }

    @Test
    void shouldRemoveTestNamesWhenTheExerciseHidesThem() {
        List<FeedbackItemDTO> items = List.of(testCaseItem(ALWAYS_ID, Visibility.ALWAYS));

        List<FeedbackItemDTO> visibleItems = FeedbackItemDTO.filterForStudents(items, true, programmingExercise(false));

        assertThat(visibleItems).singleElement().satisfies(item -> {
            assertThat(item.testCase().testName()).isNull();
            // everything else stays, so that the client can still link the feedback to its test case
            assertThat(item).usingRecursiveComparison().ignoringFields("testCase.testName").isEqualTo(items.getFirst());
        });
    }

    @Test
    void shouldKeepTestNamesWhenTheExerciseShowsThem() {
        List<FeedbackItemDTO> items = List.of(testCaseItem(ALWAYS_ID, Visibility.ALWAYS));

        List<FeedbackItemDTO> visibleItems = FeedbackItemDTO.filterForStudents(items, true, programmingExercise(true));

        assertThat(visibleItems).isEqualTo(items);
    }

    @Test
    void shouldKeepTheItemsForStaffUnchangedWhenFilteringForAStudent() {
        var testCase = testCase(ALWAYS_ID, Visibility.ALWAYS);
        var hiddenTestCase = testCase(NEVER_ID, Visibility.NEVER);
        List<FeedbackItemDTO> items = new ArrayList<>(List.of(testCaseItem(testCase), testCaseItem(hiddenTestCase)));

        List<FeedbackItemDTO> visibleItems = FeedbackItemDTO.filterForStudents(items, true, programmingExercise(false));

        assertThat(visibleItems).singleElement().satisfies(item -> assertThat(item.testCase().testName()).isNull());
        // staff reads the same items afterwards and needs the hidden feedback and all names
        assertThat(items).extracting(item -> item.testCase().testName()).containsExactly("test1", "test3");
        assertThat(testCase.getTestName()).isEqualTo("test1");
        assertThat(hiddenTestCase.getTestName()).isEqualTo("test3");
    }

    @Test
    void shouldSkipNullEntriesOfTheStoredFeedback() {
        var result = new Result();
        result.setFeedbacks(List.of(storedFeedback(ALWAYS_ID, Visibility.ALWAYS), storedFeedback(AFTER_DUE_DATE_ID, Visibility.AFTER_DUE_DATE)));
        // the setter drops null entries, so the entry is added to the collection itself
        result.getFeedbacks().add(null);

        List<FeedbackItemDTO> items = FeedbackItemDTO.ofStored(result);

        assertThat(items).extracting(FeedbackItemDTO::id).containsExactlyInAnyOrder(ALWAYS_ID, AFTER_DUE_DATE_ID);
        assertThat(FeedbackItemDTO.filterForStudents(items, true, new TextExercise())).extracting(FeedbackItemDTO::id).containsExactly(ALWAYS_ID);
    }

    private static List<FeedbackItemDTO> storedItemsOfEveryVisibility() {
        var result = new Result();
        result.setFeedbacks(new ArrayList<>(
                List.of(storedFeedback(ALWAYS_ID, Visibility.ALWAYS), storedFeedback(AFTER_DUE_DATE_ID, Visibility.AFTER_DUE_DATE), storedFeedback(NEVER_ID, Visibility.NEVER))));
        return FeedbackItemDTO.ofStored(result);
    }

    private static List<FeedbackItemDTO> testCaseItemsOfEveryVisibility() {
        return List.of(testCaseItem(ALWAYS_ID, Visibility.ALWAYS), testCaseItem(AFTER_DUE_DATE_ID, Visibility.AFTER_DUE_DATE), testCaseItem(NEVER_ID, Visibility.NEVER));
    }

    private static Feedback storedFeedback(long id, Visibility visibility) {
        var feedback = new Feedback().visibility(visibility);
        feedback.setId(id);
        return feedback;
    }

    private static FeedbackItemDTO testCaseItem(long id, Visibility visibility) {
        return testCaseItem(testCase(id, visibility));
    }

    private static FeedbackItemDTO testCaseItem(ProgrammingExerciseTestCase testCase) {
        var feedback = new TestCaseFeedback();
        feedback.setTestCase(testCase);
        feedback.setPositive(false);
        return FeedbackItemDTO.ofTestCase(-testCase.getId(), feedback, 0);
    }

    private static ProgrammingExerciseTestCase testCase(long id, Visibility visibility) {
        var testCase = new ProgrammingExerciseTestCase().testName("test" + id).weight(1.0).active(true).visibility(visibility);
        testCase.setId(id);
        return testCase;
    }

    private static ProgrammingExercise programmingExercise(boolean showTestNames) {
        var exercise = new ProgrammingExercise();
        exercise.setShowTestNamesToStudents(showTestNames);
        return exercise;
    }
}
