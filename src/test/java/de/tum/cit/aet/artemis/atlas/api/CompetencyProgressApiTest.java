package de.tum.cit.aet.artemis.atlas.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.dao.ConcurrencyFailureException;

import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;

class CompetencyProgressApiTest {

    @Test
    void failedRefreshDoesNotFailSavedCompletionOrSkipLinkedCompetencies() {
        var service = mock(CompetencyProgressService.class);
        var api = new CompetencyProgressApi(service, mock(), mock());
        when(service.refreshDisplayedCompetency(1L, 2L, 3L, 4L)).thenThrow(new ConcurrencyFailureException("Progress inputs changed"));

        assertThat(api.updateProgressForLectureUnit(1L, 2L, 4L, 3L)).isEmpty();

        verify(service).updateProgressForLectureUnitAsync(2L, 4L, null);
    }
}
