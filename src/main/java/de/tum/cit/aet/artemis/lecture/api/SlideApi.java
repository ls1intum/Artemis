package de.tum.cit.aet.artemis.lecture.api;

import java.time.ZonedDateTime;
import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.dto.SlideFileDTO;
import de.tum.cit.aet.artemis.lecture.repository.SlideRepository;
import de.tum.cit.aet.artemis.lecture.service.SlideService;

/**
 * API for managing slides.
 */
@Conditional(LectureEnabled.class)
@Controller
@Lazy
public class SlideApi extends AbstractLectureApi {

    private final SlideService slideService;

    private final SlideRepository slideRepository;

    public SlideApi(SlideService slideService, SlideRepository slideRepository) {
        this.slideService = slideService;
        this.slideRepository = slideRepository;
    }

    public SlideFileDTO findSlideFileByIdElseThrow(long id) {
        return slideRepository.findFileByIdElseThrow(id);
    }

    public Optional<SlideFileDTO> findFileOfCurrentSlide(long attachmentVideoUnitId, int slideNumber) {
        return slideRepository.findFileOfCurrentSlide(attachmentVideoUnitId, slideNumber);
    }

    public void handleDueDateChange(Exercise originalExercise, Exercise updatedExercise) {
        slideService.handleDueDateChange(originalExercise, updatedExercise);
    }

    public void handleDueDateChange(ZonedDateTime originalDueDate, Exercise updatedExercise) {
        slideService.handleDueDateChange(originalDueDate, updatedExercise);
    }
}
