package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.TestCaseFeedback;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackTextAccessDTO;
import de.tum.cit.aet.artemis.assessment.dto.TestCaseResultCountDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the {@link TestCaseFeedback} entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface TestCaseFeedbackRepository extends ArtemisJpaRepository<TestCaseFeedback, Long> {

    @Query("""
            SELECT feedback
            FROM TestCaseFeedback feedback
                LEFT JOIN FETCH feedback.testCase
                LEFT JOIN FETCH feedback.message
            WHERE feedback.result.id = :resultId
            """)
    List<TestCaseFeedback> findWithTestCaseAndMessageByResultId(@Param("resultId") long resultId);

    @Query("""
            SELECT feedback
            FROM TestCaseFeedback feedback
                LEFT JOIN FETCH feedback.testCase
            WHERE feedback.result.id IN :resultIds
            """)
    List<TestCaseFeedback> findWithTestCaseByResultIds(@Param("resultIds") Collection<Long> resultIds);

    /**
     * The ids of the test cases a result already carries feedback for, without loading the rows.
     *
     * @param resultId the id of the result
     * @return the ids of the test cases with a feedback row on that result
     */
    @Query("""
            SELECT feedback.testCase.id
            FROM TestCaseFeedback feedback
            WHERE feedback.result.id = :resultId
            """)
    Set<Long> findTestCaseIdsByResultId(@Param("resultId") long resultId);

    /**
     * The ids of the test cases a result carries a failed feedback for, without loading the rows.
     *
     * @param resultId the id of the result
     * @return the ids of the test cases with a failed feedback row on that result
     */
    @Query("""
            SELECT feedback.testCase.id
            FROM TestCaseFeedback feedback
            WHERE feedback.result.id = :resultId
                AND feedback.positive = FALSE
            """)
    Set<Long> findFailedTestCaseIdsByResultId(@Param("resultId") long resultId);

    @Query("""
            SELECT feedback
            FROM TestCaseFeedback feedback
                LEFT JOIN FETCH feedback.testCase
                LEFT JOIN FETCH feedback.message
            WHERE feedback.result.id IN :resultIds
            """)
    List<TestCaseFeedback> findWithTestCaseAndMessageByResultIds(@Param("resultIds") Collection<Long> resultIds);

    @Query("""
            SELECT message.text, testCase.visibility, result.assessmentType, result.completionDate, participation.id
            FROM TestCaseFeedback feedback
                LEFT JOIN feedback.message message
                LEFT JOIN feedback.testCase testCase
                JOIN feedback.result result
                JOIN result.submission submission
                JOIN submission.participation participation
            WHERE feedback.id = :feedbackId
            """)
    Optional<FeedbackTextAccessDTO> findTextWithAccessById(@Param("feedbackId") long feedbackId);

    /**
     * Counts for each test case how many of the given results passed and failed it. Tests that were not executed do not count.
     *
     * @param resultIds the ids of the results
     * @return one entry per test case with at least one executed test
     */
    @Query("""
            SELECT testCase.testName, SUM(CASE WHEN feedback.positive = TRUE THEN 1 ELSE 0 END), SUM(CASE WHEN feedback.positive = TRUE THEN 0 ELSE 1 END)
            FROM TestCaseFeedback feedback
                JOIN feedback.testCase testCase
            WHERE feedback.result.id IN :resultIds
                AND feedback.positive IS NOT NULL
                AND testCase.testName IS NOT NULL
            GROUP BY testCase.id, testCase.testName
            """)
    List<TestCaseResultCountDTO> countByTestCaseForResults(@Param("resultIds") Collection<Long> resultIds);

    /**
     * Resolves test-case feedback rows to the results they belong to. The synthetic ids handed to the client encode the row, not the result, so a lookup is the only way back
     * to the result — which is what identifies the affected student.
     *
     * @param feedbackIds ids of the test-case feedback rows
     * @return the distinct ids of the results those rows belong to
     */
    @Query("""
            SELECT DISTINCT feedback.result.id
            FROM TestCaseFeedback feedback
            WHERE feedback.id IN :feedbackIds
            """)
    List<Long> findResultIdsByIds(@Param("feedbackIds") Collection<Long> feedbackIds);

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM TestCaseFeedback feedback
            WHERE feedback.result.id = :resultId
            """)
    void deleteByResultId(@Param("resultId") long resultId);

    /**
     * Appends a container's feedback, replacing earlier reports in the same transaction so a failed insert preserves them.
     *
     * @param resultId            the aggregate receiving the feedback
     * @param replacedTestCaseIds test cases whose earlier reports must be removed
     * @param feedbacks           new and replacement reports for the aggregate
     */
    @Transactional
    default void appendContainerFeedback(long resultId, Set<Long> replacedTestCaseIds, Collection<TestCaseFeedback> feedbacks) {
        if (!replacedTestCaseIds.isEmpty()) {
            deleteByResultIdAndTestCaseIdIn(resultId, replacedTestCaseIds);
        }
        saveAll(feedbacks);
    }

    /**
     * Deletes the feedback a result carries for the given test cases.
     *
     * @param resultId    the id of the result
     * @param testCaseIds the ids of the test cases whose feedback is deleted
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM TestCaseFeedback feedback
            WHERE feedback.result.id = :resultId
                AND feedback.testCase.id IN :testCaseIds
            """)
    void deleteByResultIdAndTestCaseIdIn(@Param("resultId") long resultId, @Param("testCaseIds") Collection<Long> testCaseIds);

    /**
     * Removes the rows of several results at once, so a caller clearing a batch of results does not scale its query count with the batch size.
     *
     * @param resultIds ids of the results whose rows are removed; an empty collection removes nothing
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM TestCaseFeedback feedback
            WHERE feedback.result.id IN :resultIds
            """)
    void deleteByResultIds(@Param("resultIds") Collection<Long> resultIds);
}
