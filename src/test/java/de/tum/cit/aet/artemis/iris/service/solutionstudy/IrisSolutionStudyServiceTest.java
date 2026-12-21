package de.tum.cit.aet.artemis.iris.service.solutionstudy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionStudyParticipant;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSolutionStudyParticipantRepository;
import de.tum.cit.aet.artemis.iris.service.websocket.IrisChatWebsocketService;

class IrisSolutionStudyServiceTest {

    private IrisSolutionStudyParticipantRepository participants;

    private final List<IrisSolutionStudyParticipant> saved = new ArrayList<>();

    private IrisSolutionStudyService service;

    @BeforeEach
    void setUp() {
        participants = mock(IrisSolutionStudyParticipantRepository.class);
        when(participants.save(any())).thenAnswer(call -> {
            saved.add(call.getArgument(0));
            return call.getArgument(0);
        });
        service = new IrisSolutionStudyService(participants, mock(IrisChatSessionRepository.class), mock(IrisSessionRepository.class), mock(IrisChatWebsocketService.class),
                JsonMapper.builder().build());
    }

    @Test
    void aStartedStudentGetsAGroup() {
        service.assignGroup(20L, 3L, "student3", Instant.now());
        assertThat(saved).singleElement().satisfies(participant -> {
            assertThat(participant.getUserId()).isEqualTo(3L);
            assertThat(participant.getGroup()).isNotNull();
        });
    }

    @Test
    void failedInsertOnlySucceedsIfAnotherTutorAlreadyAssignedTheStudent() {
        when(participants.save(any())).thenThrow(new DataIntegrityViolationException("insert failed"));
        when(participants.existsByExerciseIdAndUserId(20L, 7L)).thenReturn(false, false, false, true);
        assertThatThrownBy(() -> service.assignGroup(20L, 7L, "student7", Instant.now())).isInstanceOf(DataIntegrityViolationException.class);
        service.assignGroup(20L, 7L, "student7", Instant.now());
    }

    @Test
    void aStudentKeepsTheGroupOnALaterStart() {
        when(participants.existsByExerciseIdAndUserId(20L, 7L)).thenReturn(true);
        service.assignGroup(20L, 7L, "student7", Instant.now());
        verify(participants, never()).save(any());
    }
}
