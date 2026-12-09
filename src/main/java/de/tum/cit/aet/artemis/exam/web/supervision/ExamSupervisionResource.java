package de.tum.cit.aet.artemis.exam.web.supervision;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastTutorInCourse;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionContextDTO;
import de.tum.cit.aet.artemis.exam.service.ExamAccessService;
import de.tum.cit.aet.artemis.exam.service.supervision.ExamSupervisionService;

/**
 * REST controller for supervising an exam on site.
 */
@Conditional(ExamEnabled.class)
@Lazy
@FeatureToggle(Feature.ExamSupervision)
@FeatureUsage(UserFeature.EXAM_SUPERVISION)
@RestController
@RequestMapping("api/exam/")
public class ExamSupervisionResource {

    private static final Logger log = LoggerFactory.getLogger(ExamSupervisionResource.class);

    private final ExamAccessService examAccessService;

    private final ExamSupervisionService examSupervisionService;

    public ExamSupervisionResource(ExamAccessService examAccessService, ExamSupervisionService examSupervisionService) {
        this.examAccessService = examAccessService;
        this.examSupervisionService = examSupervisionService;
    }

    /**
     * GET courses/{courseId}/exams/{examId}/supervision : Gets the exam and its rooms with the number of students seated in each.
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam, which has to belong to the course
     * @return 200 (OK) with the exam and its rooms
     */
    @GetMapping("courses/{courseId}/exams/{examId}/supervision")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<ExamSupervisionContextDTO> getSupervisionContext(@PathVariable long courseId, @PathVariable long examId) {
        log.debug("REST request to get the supervision context of exam {}", examId);
        examAccessService.checkExamBelongsToCourseElseThrow(courseId, examId);
        return ResponseEntity.ok(examSupervisionService.getSupervisionContext(examId));
    }
}
