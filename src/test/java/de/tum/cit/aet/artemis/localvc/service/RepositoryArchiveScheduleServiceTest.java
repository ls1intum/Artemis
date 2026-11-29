package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.localvc.service.RepositoryArchiveScheduleService.archiveDuringWindow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Pageable;

import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.localvc.config.RepositoryArchiveScheduleProperties;
import de.tum.cit.aet.artemis.localvc.domain.RepositoryArchiveCursor;
import de.tum.cit.aet.artemis.localvc.domain.RepositoryArchiveCursor.Source;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveCandidateDTO;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveExamTimesDTO;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveOwnerDTO;
import de.tum.cit.aet.artemis.localvc.repository.RepositoryArchiveCursorRepository;

class RepositoryArchiveScheduleServiceTest {

    private static final ZonedDateTime NOW = ZonedDateTime.parse("2026-11-10T02:00:00Z");

    private static final String URI_ONE = "https://git.example/git/ABC/abc-one.git";

    private static final String URI_TWO = "https://git.example/git/ABC/abc-two.git";

    private final RepositoryArchiveCursorRepository inventory = mock();

    private final LocalVCRepositoryStorageService storage = mock();

    private final RepositoryArchiveScheduleProperties settings = new RepositoryArchiveScheduleProperties(false, 2, Duration.ofDays(15), LocalTime.of(2, 0), LocalTime.of(6, 0),
            ZoneOffset.UTC, Set.of(1L));

    private final RepositoryArchiveEligibility eligibility = new RepositoryArchiveEligibility(inventory, settings);

    private final Runnable archive = archiveDuringWindow(settings, () -> new RepositoryArchiveScheduleService(inventory, storage, settings, URI.create("https://git.example")));

    @AfterEach
    void resetClock() {
        TimeUtil.resetClock();
    }

    @Test
    void usesElapsedDaysAndRequiresEveryOwnerToBeClosed() {
        var old = NOW.minusDays(200);
        assertThat(eligibility.eligible(List.of(course(false, NOW.minusDays(15), old, NOW.plusDays(1))), "ABC", NOW)).isTrue();
        assertThat(eligibility.eligible(List.of(course(false, NOW.minusDays(15).plusSeconds(1), old, old)), "ABC", NOW)).isFalse();
        assertThat(eligibility.eligible(List.of(course(true, old, old, NOW)), "ABC", NOW)).isFalse();
        assertThat(eligibility.eligible(List.of(course(false, null, null, old)), "ABC", NOW)).isTrue();
        assertThat(eligibility.eligible(List.of(course(false, null, null, null)), "ABC", NOW)).isFalse();
        assertThat(eligibility.eligible(List.of(course(false, null, old, old), course(false, NOW, old, old)), "ABC", NOW)).isFalse();
        assertThat(eligibility.eligible(List.of(), "ABC", NOW)).isFalse();
        assertThat(eligibility.eligible(List.of(course(false, null, old, old)), "WRONG", NOW)).isFalse();
    }

    @Test
    void protectsTheLongestRealExamAllowanceAndGraceIncludingForStaff() {
        var exam = exam(ExamMode.REAL, false);
        when(inventory.findExamTimes(72, false)).thenReturn(new ArchiveExamTimesDTO(true, 7200, null));
        ZonedDateTime boundary = exam.examStart().plusSeconds(7200 + 180).plusDays(15);
        assertThat(eligibility.eligible(List.of(exam), "ABC", boundary.minusSeconds(1))).isFalse();
        assertThat(eligibility.eligible(List.of(exam), "ABC", boundary)).isTrue();
        assertThat(eligibility.eligible(List.of(exam(ExamMode.REAL, true)), "ABC", boundary)).isFalse();
    }

    @Test
    void testExamResolvesTheExactAttemptAndDefersMissingOrIndeterminateWorkingPeriods() {
        var exam = exam(ExamMode.TEST_WITH_SUPERVISED_SESSION, false);
        when(inventory.findAttemptTimes(72, 9)).thenReturn(new ArchiveExamTimesDTO(false, null, null), new ArchiveExamTimesDTO(false, 3600, null),
                new ArchiveExamTimesDTO(true, 3600, NOW.minusDays(16)));
        assertThat(eligibility.eligible(List.of(exam), "ABC", NOW)).isFalse();
        assertThat(eligibility.eligible(List.of(exam), "ABC", NOW)).isFalse();
        assertThat(eligibility.eligible(List.of(exam), "ABC", NOW)).isTrue();
        verify(inventory, never()).findExamTimes(72, true);
    }

    @Test
    void checksClosingTimeBetweenCandidatesAndResumesFromDurablePosition() throws Exception {
        clock(NOW);
        var student = new RepositoryArchiveCursor(Source.STUDENT);
        student.checkpoint(40, NOW.minusDays(1));
        var first = new ArchiveCandidateDTO(41, URI_ONE);
        var second = new ArchiveCandidateDTO(45, URI_TWO);
        when(inventory.findAll()).thenReturn(List.of(student));
        when(inventory.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(inventory.findStudents(40, Pageable.ofSize(2))).thenReturn(List.of(first, second));
        var firstOwner = course(false, null, NOW.minusDays(300), NOW);
        var secondOwner = new ArchiveOwnerDTO(URI_TWO, 2L, false, null, "ABC", 1L, NOW, NOW.minusDays(300), null, null, null, null, null, null, null, false);
        when(inventory.findOwners(List.of(URI_ONE, URI_TWO), Pageable.ofSize(257))).thenReturn(List.of(firstOwner, secondOwner));
        when(inventory.findOwners(List.of(URI_ONE), Pageable.ofSize(257))).thenReturn(List.of(firstOwner));
        when(storage.archiveIfIdle(eq(new LocalVCRepositoryUri(URI_ONE)), any())).thenAnswer(call -> ((BooleanSupplier) call.getArgument(1)).getAsBoolean());
        when(storage.archiveIfIdle(eq(new LocalVCRepositoryUri(URI_TWO)), any())).thenAnswer(call -> {
            clock(NOW.withHour(6));
            assertThat(((BooleanSupplier) call.getArgument(1)).getAsBoolean()).isFalse();
            return false;
        });
        archive.run();
        assertThat(student.getAfterId()).isEqualTo(41);
        assertThat(student.getCompletedWindow()).isNull();
        verify(inventory, never()).findStudents(45, Pageable.ofSize(2));

        clock(NOW.plusDays(1));
        when(inventory.findStudents(41, Pageable.ofSize(2))).thenReturn(List.of(second));
        when(inventory.findOwners(List.of(URI_TWO), Pageable.ofSize(257))).thenReturn(List.of(secondOwner), List.of());
        doAnswer(call -> {
            assertThat(((BooleanSupplier) call.getArgument(1)).getAsBoolean()).isFalse();
            return false;
        }).when(storage).archiveIfIdle(eq(new LocalVCRepositoryUri(URI_TWO)), any());
        archive.run();
        assertThat(student.getAfterId()).isZero();
        assertThat(student.getCompletedWindow()).isEqualTo(NOW.plusDays(1).toLocalDate());
        var order = inOrder(inventory, storage);
        order.verify(storage).archiveIfIdle(eq(new LocalVCRepositoryUri(URI_ONE)), any());
        order.verify(inventory).findStudents(41, Pageable.ofSize(2));
        order.verify(storage).archiveIfIdle(eq(new LocalVCRepositoryUri(URI_TWO)), any());
    }

    @Test
    void historicalAliasAddedAfterDiscoveryCancelsPublication() throws Exception {
        clock(NOW);
        when(inventory.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(inventory.findStudents(0, Pageable.ofSize(2))).thenReturn(List.of(new ArchiveCandidateDTO(1, URI_ONE)));
        when(inventory.findOwners(List.of(URI_ONE), Pageable.ofSize(257))).thenReturn(List.of(course(false, null, NOW.minusDays(30), NOW)));
        when(inventory.findAmbiguousProjectUri(eq("ABC"), any(), any())).thenReturn(Optional.empty(), Optional.of("https://old.example/git/ABC/abc-one.git"));
        when(storage.archiveIfIdle(eq(new LocalVCRepositoryUri(URI_ONE)), any())).thenAnswer(call -> {
            assertThat(((BooleanSupplier) call.getArgument(1)).getAsBoolean()).isFalse();
            return false;
        });
        archive.run();
        verify(storage).archiveIfIdle(eq(new LocalVCRepositoryUri(URI_ONE)), any());
    }

    @Test
    void checksPhysicalOwnersAgainUnderTheStorageLock() throws Exception {
        clock(NOW);
        String otherAddress = "https://former.example/git/ABC/abc-one.git";
        var closed = course(false, null, NOW.minusDays(30), NOW);
        var open = new ArchiveOwnerDTO(otherAddress, null, true, null, "OTHER", 1L, NOW.plusDays(30), null, null, null, null, null, null, null, null, false);
        when(inventory.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(inventory.findStudents(0, Pageable.ofSize(2))).thenReturn(List.of(new ArchiveCandidateDTO(1, URI_ONE)));
        when(inventory.findPhysicalRepositoryUris(Set.of("abc-one.git", "?", "?abc"), Pageable.ofSize(257))).thenReturn(List.of(URI_ONE), List.of(URI_ONE, otherAddress));
        when(inventory.findOwners(List.of(URI_ONE), Pageable.ofSize(257))).thenReturn(List.of(closed));
        when(inventory.findOwners(List.of(URI_ONE, otherAddress), Pageable.ofSize(257))).thenReturn(List.of(closed, open));
        when(storage.archiveIfIdle(eq(new LocalVCRepositoryUri(URI_ONE)), any())).thenAnswer(call -> {
            assertThat(((BooleanSupplier) call.getArgument(1)).getAsBoolean()).isFalse();
            return false;
        });
        archive.run();
        verify(storage).archiveIfIdle(eq(new LocalVCRepositoryUri(URI_ONE)), any());
    }

    @Test
    void aMalformedRecordDoesNotHideAnotherCandidateOnTheSamePage() throws Exception {
        clock(NOW);
        var closed = course(false, null, NOW.minusDays(30), NOW);
        when(inventory.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(inventory.findStudents(0, Pageable.ofSize(2))).thenReturn(List.of(new ArchiveCandidateDTO(1, "invalid uri"), new ArchiveCandidateDTO(2, URI_ONE)));
        when(inventory.findOwners(List.of(URI_ONE), Pageable.ofSize(257))).thenReturn(List.of(closed));
        when(storage.archiveIfIdle(eq(new LocalVCRepositoryUri(URI_ONE)), any())).thenAnswer(call -> {
            assertThat(((BooleanSupplier) call.getArgument(1)).getAsBoolean()).isTrue();
            return true;
        });
        archive.run();
        verify(storage).archiveIfIdle(eq(new LocalVCRepositoryUri(URI_ONE)), any());
    }

    @Test
    void defersWhenAnExceptionalAddressPageCannotProveThatAllOwnersAreClosed() {
        clock(NOW);
        when(inventory.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(inventory.findStudents(0, Pageable.ofSize(2))).thenReturn(List.of(new ArchiveCandidateDTO(1, URI_ONE)));
        when(inventory.findPhysicalRepositoryUris(Set.of("abc-one.git", "?", "?abc"), Pageable.ofSize(257)))
                .thenReturn(Collections.nCopies(257, "https://old.example/git/ABC/abc-%6Fne.git"));
        archive.run();
        verify(inventory, never()).findOwners(any(), any());
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void heavilySharedNamesAndOwnersDeferOnlyTheirOwnRepository(boolean tooManyAddresses) throws Exception {
        clock(NOW);
        var page = Pageable.ofSize(257);
        var closed = course(false, null, NOW.minusDays(30), NOW);
        var names = Set.of("abc-one.git", "abc-two.git", "?abc", "?");
        var secondName = Set.of("abc-two.git", "?abc", "?");
        when(inventory.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(inventory.findStudents(0, Pageable.ofSize(2))).thenReturn(List.of(new ArchiveCandidateDTO(1, URI_ONE), new ArchiveCandidateDTO(2, URI_TWO)));
        if (tooManyAddresses) {
            var addresses = Collections.nCopies(257, URI_TWO);
            when(inventory.findPhysicalRepositoryUris(names, page)).thenReturn(addresses);
            when(inventory.findPhysicalRepositoryUris(secondName, page)).thenReturn(addresses);
        }
        else {
            var sharedOwner = new ArchiveOwnerDTO(URI_TWO, null, true, null, "ABC", 1L, NOW.minusDays(30), null, null, null, null, null, null, null, null, false);
            var owners = Collections.nCopies(257, sharedOwner);
            when(inventory.findOwners(List.of(URI_ONE, URI_TWO), page)).thenReturn(owners);
            when(inventory.findOwners(List.of(URI_TWO), page)).thenReturn(owners);
        }
        when(inventory.findOwners(List.of(URI_ONE), page)).thenReturn(List.of(closed));
        when(storage.archiveIfIdle(eq(new LocalVCRepositoryUri(URI_ONE)), any())).thenAnswer(call -> ((BooleanSupplier) call.getArgument(1)).getAsBoolean());

        archive.run();

        verify(storage).archiveIfIdle(eq(new LocalVCRepositoryUri(URI_ONE)), any());
        verify(storage, never()).archiveIfIdle(eq(new LocalVCRepositoryUri(URI_TWO)), any());
    }

    @Test
    void skipsInventoryAtTheEndOfTheWindow() {
        clock(NOW.withHour(6));
        archive.run();
        verifyNoInteractions(inventory, storage);
    }

    @Test
    void rejectsConfigurationsThatCannotMakeProgressOrWouldArchiveBeforeTheDeadline() {
        var start = LocalTime.of(2, 0);
        var end = LocalTime.of(6, 0);
        var zone = ZoneId.of("UTC");
        assertThatIllegalArgumentException().isThrownBy(() -> new RepositoryArchiveScheduleProperties(false, 0, Duration.ZERO, start, end, zone, Set.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new RepositoryArchiveScheduleProperties(false, 20, Duration.ofDays(-1), start, end, zone, Set.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new RepositoryArchiveScheduleProperties(false, 20, Duration.ZERO, start, start, zone, Set.of()));
    }

    @Test
    void overnightWindowAndBothOccurrencesOfRepeatedHourHaveOneOpeningDate() {
        var overnight = new RepositoryArchiveScheduleProperties(true, 20, Duration.ZERO, LocalTime.of(23, 0), LocalTime.of(2, 30), ZoneId.of("Europe/Berlin"), Set.of());
        for (String time : List.of("2026-10-24T23:00+02:00", "2026-10-25T02:15+02:00", "2026-10-25T02:15+01:00")) {
            assertThat(overnight.windowAt(ZonedDateTime.parse(time))).isEqualTo(LocalDate.of(2026, 10, 24));
        }
        assertThat(overnight.windowAt(ZonedDateTime.parse("2026-10-25T02:30+01:00"))).isNull();
    }

    private static ArchiveOwnerDTO course(boolean practice, ZonedDateTime individual, ZonedDateTime due, ZonedDateTime end) {
        return new ArchiveOwnerDTO(URI_ONE, 9L, practice, individual, "ABC", 1L, end, due, null, null, null, null, null, null, null, false);
    }

    private static ArchiveOwnerDTO exam(ExamMode mode, boolean testRun) {
        return new ArchiveOwnerDTO(URI_ONE, 9L, testRun, null, "ABC", 1L, NOW.plusDays(90), null, null, 72L, mode, NOW.minusDays(100), NOW.minusDays(100).plusHours(1), 3600, 180,
                false);
    }

    private static void clock(ZonedDateTime date) {
        TimeUtil.setClock(Clock.fixed(date.toInstant(), date.getZone()));
    }
}
