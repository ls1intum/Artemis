package de.tum.cit.aet.artemis.text.service;


import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.AssessmentService;
import de.tum.cit.aet.artemis.assessment.service.ComplaintResponseService;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.assessment.web.ResultWebsocketService;
import de.tum.cit.aet.artemis.exam.api.ExamDateApi;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;
import de.tum.cit.aet.artemis.lti.api.LtiApi;
import de.tum.cit.aet.artemis.notification.service.notifications.SingleUserNotificationService;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

@Conditional(TextEnabled.class)
@Lazy
@Service
public class TextAssessmentService extends AssessmentService {

    private final TextBlockService textBlockService;

    public TextAssessmentService(UserRepository userRepository, ComplaintResponseService complaintResponseService, ComplaintRepository complaintRepository,
            FeedbackRepository feedbackRepository, ResultRepository resultRepository, StudentParticipationRepository studentParticipationRepository, ResultService resultService,
            SubmissionRepository submissionRepository, TextBlockService textBlockService, Optional<ExamDateApi> examDateApi, SubmissionService submissionService,
            Optional<LtiApi> ltiApi, SingleUserNotificationService singleUserNotificationService, ResultWebsocketService resultWebsocketService) {
        super(complaintResponseService, complaintRepository, feedbackRepository, resultRepository, studentParticipationRepository, resultService, submissionService,
                submissionRepository, examDateApi, userRepository, ltiApi, singleUserNotificationService, resultWebsocketService);
        this.textBlockService = textBlockService;
    }

    /**
     * Loads the feedback of an assessment and the text blocks of its submission, which are computed from the text if none are stored.
     *
     * @param textSubmission Text Submission to be assessed
     * @param result         the assessment
     */
    public void prepareSubmissionForAssessment(TextSubmission textSubmission, Result result) {
        // Load Feedback already created for this assessment
        result.setFeedbacks(feedbackRepository.findByResult(result));
        result.setSubmission(textSubmission); // make sure this is not a Hibernate Proxy

        // Fetch feedback text blocks
        final var textBlocks = textBlockService.findAllBySubmissionId(textSubmission.getId());
        textSubmission.setBlocks(textBlocks);

        // If we did not fetch blocks from the database before, we fall back to computing them based on syntax.
        if (textBlocks.isEmpty()) {
            textBlockService.computeTextBlocksForSubmissionBasedOnSyntax(textSubmission);
        }
    }
}
