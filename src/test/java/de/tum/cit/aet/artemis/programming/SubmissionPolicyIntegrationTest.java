package de.tum.cit.aet.artemis.programming;

import static de.tum.cit.aet.artemis.core.util.RequestUtilService.deleteProgrammingExerciseParamsFalse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.awaitility.Awaitility.await;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.node.ObjectNode;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.buildagent.dto.BuildResult;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCIJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCITestJobDTO;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.LockRepositoryPolicy;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPenaltyPolicy;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResponseDTO;
import de.tum.cit.aet.artemis.programming.dto.SubmissionPolicyDTO;
import de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.programming.repository.SubmissionPolicyRepository;

class SubmissionPolicyIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "submissionpolicyintegration";

    @Autowired
    private SubmissionPolicyRepository submissionPolicyRepository;

    private Long programmingExerciseId;

    private ProgrammingExercise programmingExercise;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
        userUtilService.addInstructor(TEST_PREFIX + "other-instructor1");
        userUtilService.addEditor(TEST_PREFIX + "other-editor");
        userUtilService.addStudent(TEST_PREFIX + "other-student1");
        var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        programmingExercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        programmingExerciseId = programmingExercise.getId();
    }

    // Beginning of getSubmissionPolicyOfProgrammingExercise tests

    @Test
    @WithMockUser(username = TEST_PREFIX + "other-student1", roles = "USER")
    void test_getSubmissionPolicyOfProgrammingExercise_forbidden_foreignStudent() throws Exception {
        test_getSubmissionPolicyOfProgrammingExercise_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "other-instructor1", roles = "USER")
    void test_getSubmissionPolicyToProgrammingExercise_forbidden_foreignInstructor() throws Exception {
        test_getSubmissionPolicyOfProgrammingExercise_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_getSubmissionPolicyToProgrammingExercise_ok() throws Exception {
        int submissionLimitIdentifier = 531267835;
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().limit(submissionLimitIdentifier).active(true).policy());
        SubmissionPolicyDTO policy = request.get(requestUrl(), HttpStatus.OK, SubmissionPolicyDTO.class);
        assertThat(policy.type()).isEqualTo(SubmissionPolicyDTO.TYPE_LOCK_REPOSITORY);
        assertThat(policy.submissionLimit()).isEqualTo(submissionLimitIdentifier);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_getSubmissionPolicyToProgrammingExercise_ok_lockRepositoryPolicyWireShape() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().limit(10).active(false).policy());

        Map<String, Object> body = getPolicyResponseBody();

        // a lock repository policy has no exceedingPenalty property, so the key must stay absent, exactly as today
        assertThat(body).containsOnlyKeys("id", "type", "submissionLimit", "active");
        assertThat(body).containsEntry("type", "lock_repository").containsEntry("submissionLimit", 10).containsEntry("active", false);
        assertThat(body.get("id")).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_getSubmissionPolicyToProgrammingExercise_ok_submissionPenaltyPolicyWireShape() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.submissionPenalty().limit(7).penalty(3.5).active(false).policy());

        Map<String, Object> body = getPolicyResponseBody();

        assertThat(body).containsOnlyKeys("id", "type", "submissionLimit", "exceedingPenalty", "active");
        assertThat(body).containsEntry("type", "submission_penalty").containsEntry("submissionLimit", 7).containsEntry("exceedingPenalty", 3.5).containsEntry("active", false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_getSubmissionPolicyToProgrammingExercise_ok_noPolicy_emptyBody() throws Exception {
        // the client maps an empty body to undefined; an empty JSON object would break its no-policy branch
        String body = request.get(requestUrl(), HttpStatus.OK, String.class);
        assertThat(body).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_getSubmissionPolicyToProgrammingExercise_ok_queryCount() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().limit(10).active(true).policy());

        SubmissionPolicyDTO policy = assertThatDb(() -> request.get(requestUrl(), HttpStatus.OK, SubmissionPolicyDTO.class)).hasBeenCalledAtMostTimes(10);
        assertThat(policy.submissionLimit()).isEqualTo(10);
    }

    // Beginning of addSubmissionPolicyToProgrammingExercise tests

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_forbidden_student() throws Exception {
        test_addSubmissionPolicyToProgrammingExercise_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_forbidden_tutor() throws Exception {
        test_addSubmissionPolicyToProgrammingExercise_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_forbidden_editor() throws Exception {
        test_addSubmissionPolicyToProgrammingExercise_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "other-instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_forbidden_foreignInstructor() throws Exception {
        test_addSubmissionPolicyToProgrammingExercise_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_forbidden_exerciseNotPresent() throws Exception {
        request.post(requestUrlWrongId(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.any()), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_badRequest_exerciseHasPolicy() throws Exception {
        addAnySubmissionPolicyToExercise();
        addSubmissionPolicy_badRequest(SubmissionPolicyBuilder.any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_badRequest_policyHasId() throws Exception {
        addSubmissionPolicy_badRequest(SubmissionPolicyBuilder.lockRepo().id(12L).policy());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_badRequest_submissionLimitNull() throws Exception {
        addSubmissionPolicy_badRequest(SubmissionPolicyBuilder.lockRepo().active(true).limit(null).policy());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_badRequest_submissionLimitSmallerOne() throws Exception {
        addSubmissionPolicy_badRequest(SubmissionPolicyBuilder.lockRepo().active(true).limit(0).policy());
        addSubmissionPolicy_badRequest(SubmissionPolicyBuilder.lockRepo().active(true).limit(-1000).policy());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_badRequest_submissionPenaltyNull() throws Exception {
        addSubmissionPolicy_badRequest(SubmissionPolicyBuilder.submissionPenalty().active(true).limit(10).penalty(null).policy());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_badRequest_submissionPenaltySmallerEqualZero() throws Exception {
        addSubmissionPolicy_badRequest(SubmissionPolicyBuilder.submissionPenalty().active(true).limit(10).penalty(0.0).policy());
        addSubmissionPolicy_badRequest(SubmissionPolicyBuilder.submissionPenalty().active(true).limit(10).penalty(-12.0).policy());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_badRequest_activeNull() throws Exception {
        request.post(requestUrl(), new SubmissionPolicyDTO(null, SubmissionPolicyDTO.TYPE_SUBMISSION_PENALTY, 10, 10.0, null), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_ok_lockRepositoryPolicy() throws Exception {
        request.post(requestUrl(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.lockRepo().active(false).limit(10).policy()), HttpStatus.CREATED);
        assertThat(currentPolicy().getClass()).isEqualTo(LockRepositoryPolicy.class);
        assertThat(currentPolicy().getSubmissionLimit()).isEqualTo(10);
        assertThat(currentPolicy().isActive()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_ok_submissionPenaltyPolicy() throws Exception {
        request.post(requestUrl(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.submissionPenalty().active(false).limit(15).penalty(14.0).policy()), HttpStatus.CREATED);
        assertThat(currentPolicy().getClass()).isEqualTo(SubmissionPenaltyPolicy.class);
        assertThat(currentPolicy().getSubmissionLimit()).isEqualTo(15);
        assertThat(currentPolicy().isActive()).isFalse();
        assertThat(((SubmissionPenaltyPolicy) currentPolicy()).getExceedingPenalty()).isEqualTo(14.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_ok_lockRepositoryPolicyWireShapeAndSingleRow() throws Exception {
        // the client posts exactly these four properties for a new lock repository policy
        String response = request.postWithResponseBodyString(requestUrl(), new SubmissionPolicyDTO(null, "lock_repository", 10, null, false), HttpStatus.CREATED);
        Map<String, Object> body = asJsonMap(response);

        assertThat(body).containsOnlyKeys("id", "type", "submissionLimit", "active");
        assertThat(body).containsEntry("type", "lock_repository").containsEntry("submissionLimit", 10).containsEntry("active", false);

        // exactly one submission_policy row is attached to the exercise (no duplicate from a second save)
        var storedPolicies = submissionPolicyRepository.findAllByProgrammingExerciseIds(Set.of(programmingExerciseId));
        assertThat(storedPolicies).hasSize(1);
        assertThat(storedPolicies.iterator().next().getId()).isEqualTo(((Number) body.get("id")).longValue());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_addSubmissionPolicyToProgrammingExercise_ok_submissionPenaltyPolicyWireShape() throws Exception {
        String response = request.postWithResponseBodyString(requestUrl(), new SubmissionPolicyDTO(null, "submission_penalty", 15, 14.0, false), HttpStatus.CREATED);
        Map<String, Object> body = asJsonMap(response);

        assertThat(body).containsOnlyKeys("id", "type", "submissionLimit", "exceedingPenalty", "active");
        assertThat(body).containsEntry("type", "submission_penalty").containsEntry("submissionLimit", 15).containsEntry("exceedingPenalty", 14.0).containsEntry("active", false);

        assertThat(submissionPolicyRepository.findAllByProgrammingExerciseIds(Set.of(programmingExerciseId))).hasSize(1);
    }

    // Beginning of updateSubmissionPolicy tests

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void test_updateSubmissionPolicy_forbidden_student() throws Exception {
        test_updateSubmissionPolicy_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void test_updateSubmissionPolicy_forbidden_tutor() throws Exception {
        test_updateSubmissionPolicy_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void test_updateSubmissionPolicy_forbidden_editor() throws Exception {
        test_updateSubmissionPolicy_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "other-instructor1", roles = "USER")
    void test_updateSubmissionPolicy_forbidden_foreignInstructor() throws Exception {
        test_updateSubmissionPolicy_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_forbidden_exerciseNotPresent() throws Exception {
        request.patch(requestUrlWrongId(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.any()), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_badRequest_policyNotPresent() throws Exception {
        request.patch(requestUrl(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.any()), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_badRequest_activeNull() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy());
        request.patch(requestUrl(), new SubmissionPolicyDTO(null, SubmissionPolicyDTO.TYPE_LOCK_REPOSITORY, 15, null, null), HttpStatus.BAD_REQUEST);
        assertThat(currentPolicy().isActive()).isTrue();
        assertThat(currentPolicy().getSubmissionLimit()).isEqualTo(10);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_ok_lockRepositoryPolicy() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy());
        request.patch(requestUrl(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.lockRepo().active(true).limit(15).policy()), HttpStatus.OK);
        assertThat(currentPolicy().getSubmissionLimit()).isEqualTo(15);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_ok_lockRepositoryPolicy_newLimitGreater() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(2).policy());
        ProgrammingExerciseStudentParticipation participation1 = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise,
                TEST_PREFIX + "student1");
        ProgrammingExerciseStudentParticipation participation2 = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise,
                TEST_PREFIX + "student2");
        programmingExerciseUtilService.addProgrammingSubmissionToResultAndParticipation(new Result().score(20.0), participation1, "commit1");
        programmingExerciseUtilService.addProgrammingSubmissionToResultAndParticipation(new Result().score(25.0), participation2, "commit2");
        programmingExerciseUtilService.addProgrammingSubmissionToResultAndParticipation(new Result().score(30.0), participation2, "commit3");
        request.patch(requestUrl(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.lockRepo().active(true).limit(3).policy()), HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_ok_lockRepositoryPolicy_newLimitSmaller() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(3).policy());
        ProgrammingExerciseStudentParticipation participation1 = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise,
                TEST_PREFIX + "student1");
        ProgrammingExerciseStudentParticipation participation2 = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise,
                TEST_PREFIX + "student2");
        programmingExerciseUtilService.addProgrammingSubmissionToResultAndParticipation(new Result().score(20.0), participation1, TEST_PREFIX + "commit1");
        programmingExerciseUtilService.addProgrammingSubmissionToResultAndParticipation(new Result().score(25.0), participation2, TEST_PREFIX + "commit2");
        programmingExerciseUtilService.addProgrammingSubmissionToResultAndParticipation(new Result().score(30.0), participation2, TEST_PREFIX + "commit3");
        request.patch(requestUrl(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.lockRepo().active(true).limit(2).policy()), HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_ok_submissionPenaltyPolicy() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.submissionPenalty().active(true).limit(10).penalty(10.0).policy());
        request.patch(requestUrl(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.submissionPenalty().active(true).limit(15).penalty(10.0).policy()), HttpStatus.OK);
        assertThat(currentPolicy().getSubmissionLimit()).isEqualTo(15);
        assertThat(((SubmissionPenaltyPolicy) currentPolicy()).getExceedingPenalty()).isEqualTo(10.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_ok_sameType_keepsPolicyRow() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy());
        Long policyId = currentPolicy().getId();

        // the update form rebuilds its request body from the loaded policy, id included
        String response = request.patchWithResponseBody(requestUrl(), new SubmissionPolicyDTO(policyId, "lock_repository", 15, null, true), String.class, HttpStatus.OK);
        Map<String, Object> body = asJsonMap(response);

        assertThat(body).containsOnlyKeys("id", "type", "submissionLimit", "active");
        assertThat(body).containsEntry("type", "lock_repository").containsEntry("submissionLimit", 15).containsEntry("active", true);
        assertThat(((Number) body.get("id")).longValue()).isEqualTo(policyId);

        // the id is carried through, so the same row is updated instead of a second one being inserted
        var storedPolicies = submissionPolicyRepository.findAllByProgrammingExerciseIds(Set.of(programmingExerciseId));
        assertThat(storedPolicies).hasSize(1);
        assertThat(storedPolicies.iterator().next().getId()).isEqualTo(policyId);
        assertThat(storedPolicies.iterator().next().getSubmissionLimit()).isEqualTo(15);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_ok_typeChange_replacesPolicyRow() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy());
        Long oldPolicyId = currentPolicy().getId();

        request.patchWithResponseBody(requestUrl(), new SubmissionPolicyDTO(null, "submission_penalty", 10, 5.0, true), String.class, HttpStatus.OK);

        // the type change deletes the old row (orphanRemoval) and inserts one new row - not two
        var storedPolicies = submissionPolicyRepository.findAllByProgrammingExerciseIds(Set.of(programmingExerciseId));
        assertThat(storedPolicies).hasSize(1);
        SubmissionPolicy storedPolicy = storedPolicies.iterator().next();
        assertThat(storedPolicy).isInstanceOf(SubmissionPenaltyPolicy.class);
        assertThat(storedPolicy.getId()).isNotEqualTo(oldPolicyId);
        assertThat(storedPolicy.getSubmissionLimit()).isEqualTo(10);
        assertThat(((SubmissionPenaltyPolicy) storedPolicy).getExceedingPenalty()).isEqualTo(5.0);
        assertThat(submissionPolicyRepository.findById(oldPolicyId)).isEmpty();
        assertThat(currentPolicy().getId()).isEqualTo(storedPolicy.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_ok_typeChangeWithPreviousId_replacesPolicyRow() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy());
        Long oldPolicyId = currentPolicy().getId();

        String response = request.patchWithResponseBody(requestUrl(), new SubmissionPolicyDTO(oldPolicyId, "submission_penalty", 4, 2.0, true), String.class, HttpStatus.OK);
        Map<String, Object> body = asJsonMap(response);

        assertThat(body).containsEntry("type", "submission_penalty").containsEntry("submissionLimit", 4).containsEntry("exceedingPenalty", 2.0).containsEntry("active", true);
        assertThat(((Number) body.get("id")).longValue()).isNotEqualTo(oldPolicyId);

        var storedPolicies = submissionPolicyRepository.findAllByProgrammingExerciseIds(Set.of(programmingExerciseId));
        assertThat(storedPolicies).hasSize(1);
        SubmissionPolicy storedPolicy = storedPolicies.iterator().next();
        assertThat(storedPolicy).isInstanceOf(SubmissionPenaltyPolicy.class);
        assertThat(storedPolicy.getSubmissionLimit()).isEqualTo(4);
        assertThat(((SubmissionPenaltyPolicy) storedPolicy).getExceedingPenalty()).isEqualTo(2.0);
        assertThat(submissionPolicyRepository.findById(oldPolicyId)).isEmpty();
        assertThat(currentPolicy().getId()).isEqualTo(storedPolicy.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateSubmissionPolicy_ok_typeChangeWithPreviousId_penaltyToLockRepository() throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.submissionPenalty().active(true).limit(10).penalty(5.0).policy());
        Long oldPolicyId = currentPolicy().getId();

        String response = request.patchWithResponseBody(requestUrl(), new SubmissionPolicyDTO(oldPolicyId, "lock_repository", 3, null, true), String.class, HttpStatus.OK);
        Map<String, Object> body = asJsonMap(response);

        assertThat(body).containsOnlyKeys("id", "type", "submissionLimit", "active");
        assertThat(body).containsEntry("type", "lock_repository").containsEntry("submissionLimit", 3).containsEntry("active", true);
        assertThat(((Number) body.get("id")).longValue()).isNotEqualTo(oldPolicyId);

        var storedPolicies = submissionPolicyRepository.findAllByProgrammingExerciseIds(Set.of(programmingExerciseId));
        assertThat(storedPolicies).hasSize(1);
        SubmissionPolicy storedPolicy = storedPolicies.iterator().next();
        assertThat(storedPolicy).isInstanceOf(LockRepositoryPolicy.class);
        assertThat(storedPolicy.getSubmissionLimit()).isEqualTo(3);
        assertThat(submissionPolicyRepository.findById(oldPolicyId)).isEmpty();
        assertThat(currentPolicy().getId()).isEqualTo(storedPolicy.getId());
    }

    // Beginning of toggleSubmissionPolicy tests

    @Test
    void test_replaceFor_keepsThePolicyIfTheReplacementCannotBeStored() {
        programmingExerciseUtilService.addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy(), programmingExercise);
        Long policyId = currentPolicy().getId();
        SubmissionPolicy policyOfUnknownType = new SubmissionPolicy() {

            @Override
            public String toString() {
                return "a policy that has no table";
            }
        };

        assertThatExceptionOfType(InvalidDataAccessApiUsageException.class).isThrownBy(() -> submissionPolicyRepository.replaceFor(programmingExercise, policyOfUnknownType));

        assertThat(currentPolicy().getId()).isEqualTo(policyId);
    }

    @Test
    void test_createFor_neverChangesThePolicyOfAnotherExercise() {
        programmingExerciseUtilService.addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy(), programmingExercise);
        Long policyId = currentPolicy().getId();
        var otherExercise = ExerciseUtilService.getFirstExerciseWithType(programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX),
                ProgrammingExercise.class);

        var created = submissionPolicyRepository.createFor(otherExercise, SubmissionPolicyBuilder.lockRepo().id(policyId).active(true).limit(3).policy());

        assertThat(created.getId()).isNotEqualTo(policyId);
        assertThat(currentPolicy().getId()).isEqualTo(policyId);
        assertThat(currentPolicy().getSubmissionLimit()).isEqualTo(10);
    }

    @Test
    void test_aPolicyBelongsToExactlyOneExercise() {
        programmingExerciseUtilService.addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy(), programmingExercise);
        SubmissionPolicy withoutExercise = SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy();
        SubmissionPolicy second = SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy();
        second.setProgrammingExercise(programmingExercise);

        assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(() -> submissionPolicyRepository.saveAndFlush(withoutExercise));
        assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(() -> submissionPolicyRepository.saveAndFlush(second));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_deletingAnExerciseDeletesItsPolicy() throws Exception {
        programmingExerciseUtilService.addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(10).policy(), programmingExercise);
        Long policyId = currentPolicy().getId();

        request.delete("/api/programming/programming-exercises/" + programmingExerciseId, HttpStatus.ACCEPTED, deleteProgrammingExerciseParamsFalse());

        await().untilAsserted(() -> assertThat(submissionPolicyRepository.findById(policyId)).isEmpty());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void test_toggleSubmissionPolicy_forbidden_student() throws Exception {
        test_toggleSubmissionPolicy_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void test_toggleSubmissionPolicy_forbidden_tutor() throws Exception {
        test_toggleSubmissionPolicy_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void test_toggleSubmissionPolicy_forbidden_editor() throws Exception {
        test_toggleSubmissionPolicy_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "other-instructor1", roles = "USER")
    void test_toggleSubmissionPolicy_forbidden_foreignInstructor() throws Exception {
        test_toggleSubmissionPolicy_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_toggleSubmissionPolicy_forbidden_exerciseNotPresent() throws Exception {
        request.put(requestUrlWrongId() + activate(true), null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_toggleSubmissionPolicy_badRequest_policyNotPresent() throws Exception {
        request.put(requestUrl() + activate(true), null, HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_toggleSubmissionPolicy_badRequest_policyActiveStatusMatchesRequest(boolean activate) throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(activate).limit(10).policy());
        request.put(requestUrl() + activate(activate), null, HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_toggleSubmissionPolicy_ok_lockRepositoryPolicy(boolean activate) throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(activate).limit(10).policy());
        request.put(requestUrl() + activate(!activate), null, HttpStatus.OK);
        assertThat(currentPolicy().isActive()).isEqualTo(!activate);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_toggleSubmissionPolicy_ok_submissionPenaltyPolicy(boolean activate) throws Exception {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.submissionPenalty().active(activate).penalty(10.0).limit(10).policy());
        request.put(requestUrl() + activate(!activate), null, HttpStatus.OK);
        assertThat(currentPolicy().isActive()).isEqualTo(!activate);
    }

    // Beginning of removeSubmissionPolicyFromProgrammingExercise tests

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void test_removeSubmissionPolicyFromProgrammingExercise_forbidden_student() throws Exception {
        test_removeSubmissionPolicyFromProgrammingExercise_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void test_removeSubmissionPolicyFromProgrammingExercise_forbidden_tutor() throws Exception {
        test_removeSubmissionPolicyFromProgrammingExercise_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void test_removeSubmissionPolicyFromProgrammingExercise_forbidden_editor() throws Exception {
        test_removeSubmissionPolicyFromProgrammingExercise_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "other-instructor1", roles = "USER")
    void test_removeSubmissionPolicyFromProgrammingExercise_forbidden_foreignInstructor() throws Exception {
        test_removeSubmissionPolicyFromProgrammingExercise_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_removeSubmissionPolicyFromProgrammingExercise_badRequest_noPolicyPresent() throws Exception {
        request.delete(requestUrl(), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_removeSubmissionPolicyFromProgrammingExercise_forbidden_exerciseNotPresent() throws Exception {
        request.delete(requestUrlWrongId(), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_removeSubmissionPolicyFromProgrammingExercise_ok() throws Exception {
        addAnySubmissionPolicyToExercise();
        request.delete(requestUrl(), HttpStatus.OK);
    }

    // Beginning of other tests

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void test_getParticipationSubmissionCount() throws Exception {
        ProgrammingExerciseStudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise,
                TEST_PREFIX + "student1");
        int numberOfSubmissionsForSubmissionPolicy = request.get("/api/programming/participations/" + participation.getId() + "/submission-count", HttpStatus.OK, Integer.class);
        assertThat(numberOfSubmissionsForSubmissionPolicy).isZero();

        Submission submission1 = participationUtilService.addSubmission(participation, new ProgrammingSubmission().commitHash("first").type(SubmissionType.MANUAL));
        participationUtilService.addResultToSubmission(participation, submission1);
        numberOfSubmissionsForSubmissionPolicy = request.get("/api/programming/participations/" + participation.getId() + "/submission-count", HttpStatus.OK, Integer.class);
        assertThat(numberOfSubmissionsForSubmissionPolicy).isOne();

        Submission submission2 = participationUtilService.addSubmission(participation, new ProgrammingSubmission().commitHash("second").type(SubmissionType.MANUAL));
        numberOfSubmissionsForSubmissionPolicy = request.get("/api/programming/participations/" + participation.getId() + "/submission-count", HttpStatus.OK, Integer.class);
        assertThat(numberOfSubmissionsForSubmissionPolicy).isOne();

        participationUtilService.addResultToSubmission(participation, submission2);

        numberOfSubmissionsForSubmissionPolicy = request.get("/api/programming/participations/" + participation.getId() + "/submission-count", HttpStatus.OK, Integer.class);
        assertThat(numberOfSubmissionsForSubmissionPolicy).isEqualTo(2);

        participationUtilService.addResultToSubmission(participation, submission2);
        numberOfSubmissionsForSubmissionPolicy = request.get("/api/programming/participations/" + participation.getId() + "/submission-count", HttpStatus.OK, Integer.class);
        assertThat(numberOfSubmissionsForSubmissionPolicy).isEqualTo(2);

        // Building the same commit again must not cost the student another submission
        Submission submissionWithSameCommit = participationUtilService.addSubmission(participation, new ProgrammingSubmission().commitHash("second").type(SubmissionType.MANUAL));
        participationUtilService.addResultToSubmission(participation, submissionWithSameCommit);
        numberOfSubmissionsForSubmissionPolicy = request.get("/api/programming/participations/" + participation.getId() + "/submission-count", HttpStatus.OK, Integer.class);
        assertThat(numberOfSubmissionsForSubmissionPolicy).isEqualTo(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_processCompileOnlyResult_doesNotMarkSubmissionAsBuildFailed_whenBuildScriptSucceeds() {
        ProgrammingExerciseStudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise,
                TEST_PREFIX + "student1");
        participationUtilService.addSubmission(participation, new ProgrammingSubmission().commitHash("commit0").type(SubmissionType.MANUAL).submissionDate(ZonedDateTime.now()));

        BuildResult buildResult = new BuildResult(defaultBranch, "commit0", null, true, ZonedDateTime.now(), List.of(), List.of(), List.of(), false, 0);

        Result result = programmingExerciseGradingService.processNewProgrammingExerciseResult(participation, buildResult, false);

        assertThat(result).isNotNull();
        assertThat(result.getSubmission()).isInstanceOf(ProgrammingSubmission.class);
        assertThat(((ProgrammingSubmission) result.getSubmission()).isBuildFailed()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_processResultWithTests_doesNotMarkSubmissionAsBuildFailed() {
        ProgrammingExerciseStudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise,
                TEST_PREFIX + "student1");
        participationUtilService.addSubmission(participation, new ProgrammingSubmission().commitHash("commit0").type(SubmissionType.MANUAL).submissionDate(ZonedDateTime.now()));

        // one executed (successful) test case: the build must NOT count as failed even though the legacy
        // feedback collection stays empty - test results live in the typed test-case feedback collection
        var jobs = List.of(new LocalCIJobDTO(List.of(), List.of(new LocalCITestJobDTO("test1", List.of()))));
        BuildResult buildResult = new BuildResult(defaultBranch, "commit0", null, true, ZonedDateTime.now(), jobs, List.of(), List.of(), false, 0);

        Result result = programmingExerciseGradingService.processNewProgrammingExerciseResult(participation, buildResult, true);

        assertThat(result).isNotNull();
        assertThat(result.getTestCaseFeedbacks()).isNotEmpty();
        assertThat(result.getSubmission()).isInstanceOf(ProgrammingSubmission.class);
        assertThat(((ProgrammingSubmission) result.getSubmission()).isBuildFailed()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_processResultWithOnlyUnknownTests_doesNotMarkSubmissionAsBuildFailed() {
        ProgrammingExerciseStudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise,
                TEST_PREFIX + "student1");
        participationUtilService.addSubmission(participation, new ProgrammingSubmission().commitHash("commit0").type(SubmissionType.MANUAL).submissionDate(ZonedDateTime.now()));

        // The reported test is not one of the exercise's test cases, which is what a failed or missing solution build
        // looks like from here (the solution result is what registers them). The tests still ran, so the build did not
        // fail - there is only nothing Artemis can attribute the results to.
        var jobs = List.of(new LocalCIJobDTO(List.of(), List.of(new LocalCITestJobDTO("aTestTheExerciseDoesNotKnow", List.of()))));
        BuildResult buildResult = new BuildResult(defaultBranch, "commit0", null, true, ZonedDateTime.now(), jobs, List.of(), List.of(), false, 0);

        Result result = programmingExerciseGradingService.processNewProgrammingExerciseResult(participation, buildResult, true);

        assertThat(result).isNotNull();
        assertThat(result.getTestCaseFeedbacks()).isEmpty();
        assertThat(result.getSubmission()).isInstanceOf(ProgrammingSubmission.class);
        assertThat(((ProgrammingSubmission) result.getSubmission()).isBuildFailed()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_processCompileOnlyResult_marksSubmissionAsBuildFailed_whenBuildScriptFails() {
        ProgrammingExerciseStudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise,
                TEST_PREFIX + "student1");
        participationUtilService.addSubmission(participation, new ProgrammingSubmission().commitHash("commit0").type(SubmissionType.MANUAL).submissionDate(ZonedDateTime.now()));

        BuildResult buildResult = new BuildResult(defaultBranch, "commit0", null, false, ZonedDateTime.now(), List.of(), List.of(), List.of(), false, 1);

        Result result = programmingExerciseGradingService.processNewProgrammingExerciseResult(participation, buildResult, false);

        assertThat(result).isNotNull();
        assertThat(result.getSubmission()).isInstanceOf(ProgrammingSubmission.class);
        assertThat(((ProgrammingSubmission) result.getSubmission()).isBuildFailed()).isTrue();
    }

    private void test_getSubmissionPolicyOfProgrammingExercise_forbidden() throws Exception {
        request.get(requestUrl(), HttpStatus.FORBIDDEN, SubmissionPolicyDTO.class);
    }

    private void test_addSubmissionPolicyToProgrammingExercise_forbidden() throws Exception {
        request.post(requestUrl(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.any()), HttpStatus.FORBIDDEN);
    }

    private void test_updateSubmissionPolicy_forbidden() throws Exception {
        request.patch(requestUrl(), SubmissionPolicyDTO.of(SubmissionPolicyBuilder.any()), HttpStatus.FORBIDDEN);
    }

    private void test_toggleSubmissionPolicy_forbidden() throws Exception {
        request.put(requestUrl() + activate(true), null, HttpStatus.FORBIDDEN);
    }

    private void test_removeSubmissionPolicyFromProgrammingExercise_forbidden() throws Exception {
        request.delete(requestUrl(), HttpStatus.FORBIDDEN);
    }

    private Map<String, Object> getPolicyResponseBody() throws Exception {
        return asJsonMap(request.get(requestUrl(), HttpStatus.OK, String.class));
    }

    private Map<String, Object> asJsonMap(String response) throws Exception {
        return objectMapper.readValue(response, new TypeReference<>() {
        });
    }

    private SubmissionPolicy currentPolicy() {
        return submissionPolicyRepository.findByProgrammingExerciseId(programmingExerciseId);
    }

    private String requestUrl() {
        return "/api/programming/programming-exercises/" + programmingExerciseId + "/submission-policy";
    }

    private String requestUrlWrongId() {
        return "/api/programming/programming-exercises/" + Long.MAX_VALUE + "/submission-policy";
    }

    private String activate(boolean activate) {
        return "?activate=" + activate;
    }

    private void addSubmissionPolicyToExercise(SubmissionPolicy policy) {
        programmingExerciseUtilService.addSubmissionPolicyToExercise(policy, programmingExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateProgrammingExercise_keepsPolicyWhenRequestOmitsIt() throws Exception {
        addAnySubmissionPolicyToExercise();
        ObjectNode body = updateRequestBody();
        body.putNull("submissionPolicy");

        request.putWithResponseBody("/api/programming/programming-exercises", body, ProgrammingExerciseResponseDTO.class, HttpStatus.OK);

        assertThat(currentPolicy()).as("the update does not remove the policy").isNotNull();
        assertThat(request.get(requestUrl(), HttpStatus.OK, SubmissionPolicyDTO.class).submissionLimit()).isEqualTo(5);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void test_updateProgrammingExercise_keepsPolicyValuesWhenRequestChangesThem() throws Exception {
        addAnySubmissionPolicyToExercise();
        ObjectNode body = updateRequestBody();
        ((ObjectNode) body.get("submissionPolicy")).put("submissionLimit", 1).put("active", false);

        request.putWithResponseBody("/api/programming/programming-exercises", body, ProgrammingExerciseResponseDTO.class, HttpStatus.OK);

        SubmissionPolicyDTO policy = request.get(requestUrl(), HttpStatus.OK, SubmissionPolicyDTO.class);
        assertThat(policy.submissionLimit()).as("the update does not change the policy").isEqualTo(5);
        assertThat(policy.active()).isTrue();
    }

    private ObjectNode updateRequestBody() {
        ProgrammingExercise loaded = programmingExerciseRepository.findByIdElseThrow(programmingExerciseId);
        ObjectNode body = objectMapper.valueToTree(UpdateProgrammingExerciseDTO.of(loaded, programmingExerciseUtilService.buildConfigOf(loaded)));
        // the client sends the policy it has loaded along with the exercise
        body.set("submissionPolicy", objectMapper.valueToTree(SubmissionPolicyDTO.of(currentPolicy())));
        return body;
    }

    private void addAnySubmissionPolicyToExercise() {
        addSubmissionPolicyToExercise(SubmissionPolicyBuilder.lockRepo().active(true).limit(5).policy());
    }

    private void addSubmissionPolicy_badRequest(SubmissionPolicy submissionPolicy) throws Exception {
        request.post(requestUrl(), SubmissionPolicyDTO.of(submissionPolicy), HttpStatus.BAD_REQUEST);
    }

    private record SubmissionPolicyBuilder(SubmissionPolicy policy) {

        static SubmissionPolicy any() {
            return new LockRepositoryPolicy();
        }

        static SubmissionPolicyBuilder lockRepo() {
            return new SubmissionPolicyBuilder(new LockRepositoryPolicy());
        }

        static SubmissionPolicyBuilder submissionPenalty() {
            return new SubmissionPolicyBuilder(new SubmissionPenaltyPolicy());
        }

        SubmissionPolicyBuilder id(Long id) {
            policy.setId(id);
            return this;
        }

        SubmissionPolicyBuilder active(boolean active) {
            policy.setActive(active);
            return this;
        }

        SubmissionPolicyBuilder limit(Integer limit) {
            policy.setSubmissionLimit(limit);
            return this;
        }

        SubmissionPolicyBuilder penalty(Double penalty) {
            ((SubmissionPenaltyPolicy) policy).setExceedingPenalty(penalty);
            return this;
        }
    }

}
