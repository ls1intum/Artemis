package de.tum.cit.aet.artemis.notification.domain.setting_presets;

import java.util.Map;

import de.tum.cit.aet.artemis.notification.annotations.CourseNotificationSettingPreset;
import de.tum.cit.aet.artemis.notification.domain.NotificationChannelOption;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.AddedToChannelNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.AtlasCompetencyUpdateNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.AttachmentChangedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ChannelDeletedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.DeregisteredFromTutorialGroupNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.DuplicateTestCaseNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ExerciseAssessedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ExerciseOpenForPracticeNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ExerciseUpdatedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.IrisResponseNeedsReviewNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.IrisResponseNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewAnnouncementNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewAnswerNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewCpcPlagiarismCaseNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewExerciseNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewManualFeedbackRequestNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewMentionNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewPlagiarismCaseNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewPostNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.PlagiarismCaseVerdictNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ProgrammingBuildRunUpdateNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ProgrammingTestCasesChangedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.QuizExerciseStartedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.RegisteredToTutorialGroupNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.RemovedFromChannelNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.TutorialGroupAssignedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.TutorialGroupDeletedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.TutorialGroupSessionCancelledNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.TutorialGroupSessionReactivatedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.TutorialGroupUnassignedNotification;

@CourseNotificationSettingPreset(1)
public class DefaultUserCourseNotificationSettingPreset extends UserCourseNotificationSettingPreset {

    public DefaultUserCourseNotificationSettingPreset() {
        presetMap = Map.ofEntries(
                Map.entry(NewPostNotification.class, Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, false, NotificationChannelOption.PUSH, true)),
                Map.entry(NewAnswerNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(NewMentionNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(NewAnnouncementNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(NewExerciseNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(ExerciseOpenForPracticeNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(ExerciseAssessedNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(ExerciseUpdatedNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(QuizExerciseStartedNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(AttachmentChangedNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(NewManualFeedbackRequestNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(ChannelDeletedNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(AddedToChannelNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(RemovedFromChannelNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(DuplicateTestCaseNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, false, NotificationChannelOption.PUSH, false)),
                Map.entry(NewCpcPlagiarismCaseNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, false, NotificationChannelOption.PUSH, false)),
                Map.entry(NewPlagiarismCaseNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, false, NotificationChannelOption.PUSH, false)),
                Map.entry(ProgrammingBuildRunUpdateNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, false)),
                Map.entry(ProgrammingTestCasesChangedNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, false)),
                Map.entry(PlagiarismCaseVerdictNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(TutorialGroupAssignedNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(TutorialGroupUnassignedNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(RegisteredToTutorialGroupNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(DeregisteredFromTutorialGroupNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(TutorialGroupDeletedNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(TutorialGroupSessionCancelledNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(TutorialGroupSessionReactivatedNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, true)),
                Map.entry(IrisResponseNeedsReviewNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, true, NotificationChannelOption.PUSH, false)),
                Map.entry(IrisResponseNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, false, NotificationChannelOption.WEBAPP, false, NotificationChannelOption.PUSH, true)),
                // E-mail only; on by default so instructors hear about automatic changes unless they opt out.
                Map.entry(AtlasCompetencyUpdateNotification.class,
                        Map.of(NotificationChannelOption.EMAIL, true, NotificationChannelOption.WEBAPP, false, NotificationChannelOption.PUSH, false)));
    }
}
