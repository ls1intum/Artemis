package de.tum.cit.aet.artemis.lecture.test_repository;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.lecture.domain.Slide;
import de.tum.cit.aet.artemis.lecture.repository.SlideRepository;

@Lazy
@Repository
@Primary
public interface SlideTestRepository extends SlideRepository {

    Slide findSlideByAttachmentVideoUnitIdAndSlideNumberAndSupersededIsFalse(long attachmentVideoUnitId, int slideNumber);
}
