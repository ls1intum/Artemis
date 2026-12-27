package de.tum.cit.aet.artemis.atlas.service.competency;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyRefreshCursor;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository.PendingRefresh;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRefreshCursorRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRefreshCursorRepository.Change;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRefreshCursorRepository.Target;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyProgressTestRepository;

@ExtendWith(MockitoExtension.class)
class CompetencyProgressSchedulerTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    private static final Instant START = NOW.minusSeconds(75);

    private static final PageRequest PAGE = PageRequest.ofSize(128);

    @Mock
    private CompetencyRefreshCursorRepository cursors;

    @Mock
    private CompetencyRefreshCursor cursor;

    @Mock
    private CompetencyProgressTestRepository progress;

    @Mock
    private CompetencyProgressService service;

    private CompetencyProgressScheduler scheduler;

    @BeforeEach
    void setUp() {
        when(cursors.findByIdElseThrow(1L)).thenReturn(cursor);
        when(cursor.getModifiedAt()).thenReturn(START);
        scheduler = new CompetencyProgressScheduler(cursors, progress, service, Optional.of(Clock.fixed(NOW, ZoneOffset.UTC)));
    }

    @Test
    void coalescesAttemptsAndDeletionsForEachLearnerAndCompetency() {
        var pending = List.of(new PendingRefresh(10, 4, "first"), new PendingRefresh(11, 5, "second"));
        when(progress.findPendingRefreshes(PAGE)).thenReturn(pending);
        when(cursors.findChanges(START, 0, NOW.minusSeconds(5), PAGE)).thenReturn(List.of(new Change(1, START), new Change(2, START)));
        when(cursors.countRemainingResults(List.of(1L, 2L))).thenReturn(2L);
        when(cursors.findTargets(List.of(1L, 2L))).thenReturn(List.of(new Target(10, 4), new Target(10, 6), new Target(10, 6)));

        scheduler.refresh();

        verify(service).refreshCompetencies(Map.of(10L, Set.of(4L, 6L), 11L, Set.of(5L)), false);
        verify(progress).acknowledgeRefreshes(pending);
        verify(cursors).advance(START, 0, NOW.minusSeconds(15), 0);
    }

    @Test
    void acknowledgesDeletionsByCompetencyAndLearnerRegardlessOfTokenOrder() {
        var first = new PendingRefresh(11, 2, "a");
        var second = new PendingRefresh(10, 4, "b");
        var third = new PendingRefresh(10, 3, "c");
        when(progress.findPendingRefreshes(PAGE)).thenReturn(List.of(first, second, third));

        scheduler.refresh();

        verify(progress).acknowledgeRefreshes(List.of(third, second, first));
    }

    @Test
    void reconcilesFirstPublicationWhenTheResultWasDeletedBeforeProgressCouldBeMarked() {
        when(cursors.findChanges(START, 0, NOW.minusSeconds(5), PAGE)).thenReturn(List.of(new Change(1, START)));
        when(cursors.findTargets(List.of(1L))).thenReturn(List.of(new Target(10, 4)));
        when(cursors.countRemainingResults(List.of(1L))).thenReturn(0L);

        scheduler.refresh();

        verify(service, times(2)).refreshCompetencies(Map.of(10L, Set.of(4L)), false);
        verify(cursors).advance(START, 0, NOW.minusSeconds(15), 0);
    }

    @Test
    void resumesByIdWhenAnEntirePageHasTheSameTimestampAndSkipsUnlinkedExercises() {
        var changes = LongStream.rangeClosed(1, 128).mapToObj(id -> new Change(id, START)).toList();
        when(cursors.findChanges(START, 0, NOW.minusSeconds(5), PAGE)).thenReturn(changes);
        when(cursors.advance(START, 0, START, 128)).thenReturn(1);

        scheduler.refresh();

        verify(cursors).findChanges(START, 128, NOW.minusSeconds(5), PAGE);
        verifyNoInteractions(service);
    }

    @Test
    void handlesDeletionsWhileNoResultIsOldEnoughToBeRead() {
        var pending = List.of(new PendingRefresh(10, 4, "first"));
        when(cursor.getModifiedAt()).thenReturn(NOW);
        when(progress.findPendingRefreshes(PAGE)).thenReturn(pending);

        scheduler.refresh();

        verify(service).refreshCompetencies(Map.of(10L, Set.of(4L)), false);
        verify(progress).acknowledgeRefreshes(pending);
        verify(cursors, never()).findChanges(any(), anyLong(), any(), any());
    }

    @Test
    void failureLeavesBothSourcesAvailableForReplay() {
        when(progress.findPendingRefreshes(PAGE)).thenReturn(List.of(new PendingRefresh(10, 4, "first")));
        doThrow(new IllegalStateException("path write failed")).when(service).refreshCompetencies(any(), eq(false));

        assertThatThrownBy(scheduler::refresh).hasMessage("path write failed");

        verify(progress, never()).acknowledgeRefreshes(any());
        verify(cursors, never()).advance(START, 0, NOW.minusSeconds(15), 0);
    }
}
