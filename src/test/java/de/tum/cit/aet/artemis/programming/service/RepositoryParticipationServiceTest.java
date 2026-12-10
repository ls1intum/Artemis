package de.tum.cit.aet.artemis.programming.service;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.admin.service.RateLimitConfigurationService;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;
import de.tum.cit.aet.artemis.core.exception.RateLimitExceededException;
import de.tum.cit.aet.artemis.core.security.RateLimitType;
import de.tum.cit.aet.artemis.exercise.test_repository.ParticipationTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;

class RepositoryParticipationServiceTest {

    private final UserTestRepository userRepository = mock(UserTestRepository.class);

    private final RateLimitService rateLimitService = mock(RateLimitService.class);

    private final ParticipationTestRepository participationRepository = mock(ParticipationTestRepository.class);

    private final RateLimitConfigurationService rateLimitConfigurationService = mock(RateLimitConfigurationService.class);

    private RepositoryParticipationService service;

    @BeforeEach
    void setUp() {
        service = new RepositoryParticipationService(participationRepository, mock(), userRepository, mock(), mock(), mock(), mock(), rateLimitService,
                rateLimitConfigurationService);
        when(userRepository.getCurrentUserLogin()).thenReturn("Student1");
        when(participationRepository.findById(1L)).thenReturn(Optional.of(new ProgrammingExerciseStudentParticipation()));
    }

    @Test
    void commitBudgetIsCountedPerLowerCasedLogin() {
        service.checkCommitBudgetElseThrow(1L);

        verify(rateLimitService).enforceBudget("user:student1", RateLimitType.PROGRAMMING_BUILD_TRIGGER);
    }

    @Test
    void commitBeyondTheBudgetIsRefused() {
        doThrow(new RateLimitExceededException(30)).when(rateLimitService).enforceBudget("user:student1", RateLimitType.PROGRAMMING_BUILD_TRIGGER);

        assertThatExceptionOfType(RateLimitExceededException.class).isThrownBy(() -> service.checkCommitBudgetElseThrow(1L));
    }

    @Test
    void commitIntoTheTemplateRepositorySpendsNoBudget() {
        when(participationRepository.findById(1L)).thenReturn(Optional.of(new TemplateProgrammingExerciseParticipation()));

        service.checkCommitBudgetElseThrow(1L);

        verify(rateLimitService, never()).enforceBudget(any(), any());
    }

    @Test
    void exemptAddressSpendsNoBudget() {
        when(rateLimitConfigurationService.isExempt(any())).thenReturn(true);

        service.checkCommitBudgetElseThrow(1L);

        verify(rateLimitService, never()).enforceBudget(any(), any());
    }
}
