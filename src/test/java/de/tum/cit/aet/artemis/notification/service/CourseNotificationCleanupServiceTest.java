package de.tum.cit.aet.artemis.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationTestRepository;

@ExtendWith(MockitoExtension.class)
class CourseNotificationCleanupServiceTest {

    @Mock
    private CourseNotificationTestRepository courseNotificationRepository;

    @InjectMocks
    private CourseNotificationCleanupService courseNotificationCleanupService;

    @ParameterizedTest
    @ValueSource(ints = { 0, 3 })
    void shouldDeleteTheNotificationsThatExpiredUntilNow(int expiredNotifications) {
        when(courseNotificationRepository.deleteAllByDeletionDateBefore(any(ZonedDateTime.class))).thenReturn(expiredNotifications);

        courseNotificationCleanupService.cleanupCourseNotifications();

        var cutoff = ArgumentCaptor.forClass(ZonedDateTime.class);
        verify(courseNotificationRepository).deleteAllByDeletionDateBefore(cutoff.capture());
        assertThat(cutoff.getValue()).isCloseTo(ZonedDateTime.now(), within(1, ChronoUnit.MINUTES));
        verifyNoMoreInteractions(courseNotificationRepository);
    }
}
