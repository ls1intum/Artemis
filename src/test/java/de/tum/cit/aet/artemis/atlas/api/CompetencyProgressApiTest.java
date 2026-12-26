package de.tum.cit.aet.artemis.atlas.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.dao.ConcurrencyFailureException;

import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;

class CompetencyProgressApiTest {

    @Test
    void failedRefreshDoesNotFailSavedCompletionOrSkipLinkedCompetencies() {
        var service = mock(CompetencyProgressService.class);
        var competencies = mock(CourseCompetencyRepository.class);
        var api = new CompetencyProgressApi(service, mock(), mock(), competencies);
        when(competencies.isLinkedToLectureUnit(3L, 1L, 2L)).thenReturn(true);
        doThrow(new ConcurrencyFailureException("Progress inputs changed")).when(service).refreshForUserIds(Set.of(3L), Set.of(4L));

        assertThat(api.updateProgressForLectureUnit(1L, 2L, 4L, 3L)).isEmpty();

        verify(service).updateProgressForLectureUnitAsync(2L, 4L, null);
    }
}
