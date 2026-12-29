package de.tum.cit.aet.artemis.tutorialgroup.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.OneToOneChatRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationDTOService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.dto.StudentDTO;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.RegisteredToTutorialGroupNotification;
import de.tum.cit.aet.artemis.notification.service.CourseNotificationService;
import de.tum.cit.aet.artemis.tutorialgroup.api.TutorialGroupRegistrationApi;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupRegistration;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupRegistrationType;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupImportDataDTO;
import de.tum.cit.aet.artemis.tutorialgroup.repository.TutorialGroupSessionRepository;
import de.tum.cit.aet.artemis.tutorialgroup.test_repository.TutorialGroupRegistrationTestRepository;
import de.tum.cit.aet.artemis.tutorialgroup.test_repository.TutorialGroupTestRepository;

class TutorialGroupServiceTest {

    private final TutorialGroupRegistrationTestRepository registrationRepository = mock(TutorialGroupRegistrationTestRepository.class);

    private final TutorialGroupTestRepository groupRepository = mock(TutorialGroupTestRepository.class);

    private final UserTestRepository userRepository = mock(UserTestRepository.class);

    private final TutorialGroupChannelManagementService channels = mock(TutorialGroupChannelManagementService.class);

    private final CourseNotificationService notifications = mock(CourseNotificationService.class);

    private final TutorialGroupService service = new TutorialGroupService(registrationRepository, groupRepository, userRepository, mock(TutorialGroupSessionRepository.class),
            channels, mock(ConversationDTOService.class), notifications, mock(OneToOneChatRepository.class), mock(TutorialGroupRegistrationApi.class));

    private final Course course = new Course();

    private final TutorialGroup group = new TutorialGroup();

    @BeforeEach
    void setUp() {
        course.setId(1L);
        course.setTitle("Example course");
        group.setId(2L);
        group.setTitle("Group A");
        group.setCourse(course);
    }

    @Test
    void batchRegistrationWithExistingAndRepeatedStudentsOnlySavesAndNotifiesTheNewStudent() {
        var existingStudent = user(3L, "existing");
        var newStudent = user(4L, "new-student");
        var tutor = user(5L, "tutor");
        when(userRepository.findStudentByLoginAndCourseId(existingStudent.getLogin(), course.getId())).thenReturn(Optional.of(existingStudent));
        when(userRepository.findStudentByLoginAndCourseId(newStudent.getLogin(), course.getId())).thenReturn(Optional.of(newStudent));
        when(registrationRepository.findAllByTutorialGroup(group))
                .thenReturn(Set.of(new TutorialGroupRegistration(existingStudent, group, TutorialGroupRegistrationType.SELF_REGISTRATION)));

        service.registerMultipleStudentsViaLogin(group, List.of(existingStudent.getLogin(), newStudent.getLogin(), newStudent.getLogin()),
                TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION, tutor);

        ArgumentCaptor<Iterable<TutorialGroupRegistration>> saved = ArgumentCaptor.captor();
        verify(registrationRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).singleElement().satisfies(registration -> {
            assertThat(registration.getStudent()).isEqualTo(newStudent);
            assertThat(registration.getTutorialGroup()).isEqualTo(group);
            assertThat(registration.getType()).isEqualTo(TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION);
        });
        verify(notifications).sendCourseNotification(any(RegisteredToTutorialGroupNotification.class), eq(List.of(newStudent)));
        verifyNoMoreInteractions(notifications);
        verify(channels).addUsersToTutorialGroupChannel(group, Set.of(existingStudent, newStudent));
    }

    @Test
    void rejectedImportLeavesExistingChannelMembershipsUntouched() {
        var student = user(3L, "student");
        var importRow = new TutorialGroupImportDataDTO(group.getTitle(), new StudentDTO(student), null, null, null, null, null);
        when(groupRepository.findForImportByCourseIdAndTitleIn(course.getId(), Set.of(group.getTitle()))).thenReturn(Set.of(group));
        when(userRepository.findAllByCourseIdAndRoleAndLoginIn(course.getId(), CourseRole.STUDENT, Set.of(student.getLogin()))).thenReturn(List.of(student));
        var rejectedInsert = new DataIntegrityViolationException("Registration already exists");
        doThrow(rejectedInsert).when(registrationRepository).replaceImportedRegistrations(eq(Set.of(student)), eq(TutorialGroupRegistrationType.INSTRUCTOR_REGISTRATION),
                eq(course), any());

        assertThatThrownBy(() -> service.importRegistrations(course, Set.of(importRow))).isSameAs(rejectedInsert);

        verify(channels, never()).removeUsersFromOtherTutorialGroupChannelsInCourse(any(), any());
        verify(channels, never()).registerUsers(any(), any(), any());
    }

    private static User user(long id, String login) {
        var user = new User();
        user.setId(id);
        user.setLogin(login);
        return user;
    }
}
