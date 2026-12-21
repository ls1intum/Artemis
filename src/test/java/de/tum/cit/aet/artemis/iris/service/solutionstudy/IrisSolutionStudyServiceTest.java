package de.tum.cit.aet.artemis.iris.service.solutionstudy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionStudyExercise;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionStudyParticipant;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSolutionStudyExerciseRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSolutionStudyParticipantRepository;

class IrisSolutionStudyServiceTest {

    private IrisSolutionStudyParticipantRepository participants;

    private final List<IrisSolutionStudyParticipant> saved = new ArrayList<>();

    private IrisSolutionStudyService service;

    @BeforeEach
    void setUp() {
        var studies = mock(IrisSolutionStudyExerciseRepository.class);
        var study = new IrisSolutionStudyExercise();
        study.setId(1L);
        study.setExerciseId(20L);
        when(studies.findByExerciseId(20L)).thenReturn(Optional.of(study));
        participants = mock(IrisSolutionStudyParticipantRepository.class);
        when(participants.save(any())).thenAnswer(call -> {
            saved.add(call.getArgument(0));
            return call.getArgument(0);
        });
        service = new IrisSolutionStudyService(studies, participants, mock(IrisChatSessionRepository.class), JsonMapper.builder().build());
    }

    @Test
    void aStartedStudentGetsAGroup() {
        service.assignGroup(20L, 3L, "student3");
        assertThat(saved).singleElement().satisfies(participant -> {
            assertThat(participant.getUserId()).isEqualTo(3L);
            assertThat(participant.getGroup()).isNotNull();
        });
    }

    @Test
    void aStudentKeepsTheGroupOnALaterStart() {
        when(participants.existsByStudyExerciseIdAndUserId(1L, 7L)).thenReturn(true);
        service.assignGroup(20L, 7L, "student7");
        verify(participants, never()).save(any());
    }
}
