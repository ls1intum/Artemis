package de.tum.cit.aet.artemis.admin.service.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.domain.science.ScienceEvent;
import de.tum.cit.aet.artemis.atlas.domain.science.ScienceEventType;
import de.tum.cit.aet.artemis.atlas.test_repository.ScienceEventTestRepository;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPost;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import de.tum.cit.aet.artemis.communication.test_repository.PostTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.ReactionTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.SavedPostTestRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationFactory;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.notification.domain.GlobalNotificationType;
import de.tum.cit.aet.artemis.notification.service.GlobalNotificationSettingService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.test_repository.PlagiarismCaseTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

@WithMockUser(username = PersonalDataExportIntegrationTest.PREFIX + "student1", roles = "USER")
class PersonalDataExportIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    static final String PREFIX = "personalexport";

    @Autowired
    private DataExportCommunicationDataService communicationExport;

    @Autowired
    private DataExportScienceEventService scienceExport;

    @Autowired
    private ScienceEventTestRepository events;

    @Autowired
    private ConversationUtilService conversations;

    @Autowired
    private SavedPostTestRepository bookmarks;

    @Autowired
    private GlobalNotificationSettingService settings;

    @Autowired
    private ExamUtilService exams;

    @Autowired
    private TextExerciseUtilService textExercises;

    @Autowired
    private PlagiarismCaseTestRepository cases;

    @Autowired
    private PostTestRepository posts;

    @Autowired
    private ReactionTestRepository reactions;

    @TempDir
    private Path directory;

    private User student;

    private User other;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(PREFIX, 2, 0, 0, 0);
        student = userUtilService.getUserByLogin(PREFIX + "student1");
        other = userUtilService.getUserByLogin(PREFIX + "student2");
    }

    @Test
    void exportsOnlyOwnDataInSixQueriesAcrossConversations() throws IOException {
        var course = courseUtilService.createCourse();
        var channel = conversations.createPublicChannel(course, "discussion");
        conversations.addParticipantToConversation(channel, student.getLogin(), true);
        var group = conversations.createGroupChat(course, student, other);
        var chat = conversations.createOneToOneChat(course, student, other);
        for (int i = 0; i < 5; i++) {
            var post = conversations.addMessageToConversation(student.getLogin(), channel);
            conversations.addThreadReplyWithReactionForUserToPost(student.getLogin(), post);
        }
        conversations.addMessageWithReplyAndReactionInGroupChatOfCourseForUser(other.getLogin(), course, "another user's message");
        var completedAt = ZonedDateTime.parse("2026-03-08T15:22:05Z");
        bookmarks.save(new SavedPost(student, 1L, PostingType.ANSWER, SavedPostStatus.COMPLETED, completedAt));
        bookmarks.save(new SavedPost(other, 2L, PostingType.POST, SavedPostStatus.IN_PROGRESS, null));
        settings.createOrUpdateSetting(student, GlobalNotificationType.NEW_LOGIN, false);
        settings.createOrUpdateSetting(other, GlobalNotificationType.NEW_LOGIN, true);

        // One SELECT each for posts, replies, reactions, bookmarks, notification settings and memberships.
        assertThatDb(() -> {
            communicationExport.createCommunicationDataExport(student.getId(), directory);
            return null;
        }).hasBeenCalledAtMostTimes(6);
        // The current schema requires a course, but the migration skips the constraint on installations with orphaned conversations.
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains("from conversation_participant ")).singleElement().asString().contains("left join course ");

        var messages = readCsv("course_" + course.getShortName() + "/messages_posts_reactions.csv");
        assertThat(messages).hasSize(23).filteredOn(row -> row.size() == 1).extracting(row -> row.get(0)).containsExactly("Messages/Posts", "Thread replies", "Reactions");
        assertThat(messages).filteredOn(row -> row.size() == 2).hasSize(5).extracting(row -> row.get(0)).containsOnly("test");
        assertThat(messages).filteredOn(row -> row.get(0).equals("answer post")).hasSize(5).extracting(row -> row.get(2)).containsOnly("test");
        var targets = messages.stream().filter(row -> row.get(0).equals("heart")).map(row -> row.get(2)).toList();
        assertThat(targets).hasSize(10);
        assertThat(targets.subList(0, 5)).containsOnly("test");
        assertThat(targets.subList(5, 10)).containsOnly("answer post");
        assertThat(readCsv("saved_posts.csv")).singleElement().satisfies(row -> {
            assertThat(row.get("post_id")).isEqualTo("1");
            assertThat(row.get("post_type")).isEqualTo("ANSWER");
            assertThat(row.get("status")).isEqualTo("COMPLETED");
            assertThat(ZonedDateTime.parse(row.get("completed_at")).toInstant()).isEqualTo(completedAt.toInstant());
        });
        assertThat(readCsv("notification_settings.csv")).singleElement().satisfies(row -> {
            assertThat(row.get("notification_type")).isEqualTo("NEW_LOGIN");
            assertThat(row.get("enabled")).isEqualTo("false");
        });
        assertThat(readCsv("conversation_participations.csv"))
                .extracting(row -> row.get("course_title"), row -> row.get("conversation_type"), row -> row.get("conversation_name"), row -> row.get("is_hidden"))
                .containsExactlyInAnyOrder(tuple(course.getTitle(), "Channel", "discussion", "true"),
                        tuple(course.getTitle(), "Group Chat", "Group Chat #" + group.getId(), "false"),
                        tuple(course.getTitle(), "Direct Message", "Direct Message #" + chat.getId(), "false"));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void routesPlagiarismDiscussionsToTheExerciseCourseAndExcludesCaseReplies(boolean exam) throws IOException {
        Exercise exercise = exam ? exams.addCourseExamExerciseGroupWithOneModelingExercise() : textExercises.createSampleTextExercise(courseUtilService.createCourse());
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setExercise(exercise);
        plagiarismCase.setStudent(student);
        var post = new Post();
        post.setAuthor(student);
        post.setContent("case discussion");
        post.setPlagiarismCase(cases.save(plagiarismCase));
        post = posts.save(post);
        conversations.addThreadReplyWithReactionForUserToPost(student.getLogin(), post);
        var reaction = ConversationFactory.createReactionForUser(student);
        reaction.setPost(post);
        reactions.save(reaction);

        communicationExport.createCommunicationDataExport(student.getId(), directory);

        var rows = readCsv("course_" + exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getShortName() + "/messages_posts_reactions.csv");
        assertThat(rows).extracting(row -> row.get(0)).containsExactly("Messages/Posts", "case discussion", "Thread replies", "Reactions", "heart", "heart");
        assertThat(rows.get(4).get(2)).isEqualTo("case discussion");
        assertThat(rows.get(5).get(2)).isEqualTo("answer post");
    }

    @Test
    void preservesIdenticalEventsAndOptionalIdsForTheRequestedLogin() throws IOException {
        var time = ZonedDateTime.parse("2026-03-08T15:22:05Z");
        var courseId = courseUtilService.createCourse().getId();
        events.saveAll(List.of(ScienceEvent.of(student.getLogin(), ScienceEventType.LECTURE__OPEN, 42L, null, time),
                ScienceEvent.of(student.getLogin(), ScienceEventType.LECTURE__OPEN, 42L, null, time),
                ScienceEvent.of(student.getLogin(), ScienceEventType.SCIENCE__OPT_IN, null, courseId, time),
                ScienceEvent.of(other.getLogin(), ScienceEventType.EXERCISE__OPEN, 43L, courseId, time)));

        assertThatDb(() -> {
            scienceExport.createScienceEventExport(student.getLogin(), directory);
            return null;
        }).hasBeenCalledTimes(1);

        var rows = readCsv("science_events.csv");
        assertThat(rows).extracting(row -> row.get("event_type"), row -> row.get("course_id"), row -> row.get("resource_id"))
                .containsExactlyInAnyOrder(tuple("LECTURE__OPEN", "", "42"), tuple("LECTURE__OPEN", "", "42"), tuple("SCIENCE__OPT_IN", courseId.toString(), ""));
        assertThat(rows).allSatisfy(row -> assertThat(ZonedDateTime.parse(row.get("timestamp")).toInstant()).isEqualTo(time.toInstant()));
    }

    private List<CSVRecord> readCsv(String file) throws IOException {
        try (var reader = Files.newBufferedReader(directory.resolve(file));
                var parser = CSVParser.parse(reader, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get())) {
            return parser.getRecords();
        }
    }
}
