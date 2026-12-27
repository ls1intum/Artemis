package de.tum.cit.aet.artemis.globalsearch.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.communication.domain.Faq;
import de.tum.cit.aet.artemis.communication.domain.FaqState;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.test_repository.FaqTestRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema.Properties;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema.TypeValues;
import de.tum.cit.aet.artemis.globalsearch.dto.MissingEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ChannelSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.CourseSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ExamSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.FaqSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.LectureSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.LectureUnitSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.IngestionCoverageSetLoader.ExpectedSets;
import de.tum.cit.aet.artemis.globalsearch.service.IngestionCoverageSetLoader.PresentSets;
import de.tum.cit.aet.artemis.globalsearch.service.embedding.SearchableEntityChunker;
import de.tum.cit.aet.artemis.iris.dto.IrisCitationMetaDTO;
import de.tum.cit.aet.artemis.iris.service.IrisCitationService;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

@EnabledIf("isWeaviateEnabled")
@WithMockUser(username = "instructor", roles = "INSTRUCTOR")
class SearchMetadataIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ConversationUtilService conversationUtilService;

    @Autowired
    private ChannelRepository channelRepository;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private CourseUtilService courseUtilService;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private FaqTestRepository faqRepository;

    @Autowired
    private IngestionBrowserGapService gapService;

    @Autowired
    private SearchableEntityResolver resolver;

    @Autowired
    private IrisCitationService citationService;

    static boolean isWeaviateEnabled() {
        return weaviateContainer != null && weaviateContainer.isRunning();
    }

    @Test
    void labelsMissingEntitiesInOneQueryPerTypeAndPreservesIndexFields() {
        var exercise = examUtilService.addCourseExamExerciseGroupWithOneModelingExercise("Model");
        var exam = examRepository.findById(exercise.getExam().getId()).orElseThrow();
        var course = exercise.getExam().getCourse();
        long courseId = course.getId();
        var channel = conversationUtilService.createPublicChannel(course, "discussion");
        var faq = new Faq();
        faq.setQuestionTitle("Where?");
        faq.setQuestionAnswer("Here");
        faq.setFaqState(FaqState.ACCEPTED);
        faq.setCourse(course);
        faqRepository.save(faq);
        var lecture = lectureUtilService.createLecture(course);
        var text = lectureUtilService.createTextUnit(lecture);
        var exerciseUnit = lectureUtilService.createExerciseUnit(exercise, lecture);

        var expected = new ExpectedSets(Map.of(courseId, Set.of(exercise.getId())), Map.of(courseId, Set.of(lecture.getId())),
                Map.of(courseId, Set.of(text.getId(), exerciseUnit.getId())), Map.of(courseId, Set.of(exam.getId())), Map.of(courseId, Set.of(faq.getId())),
                Map.of(courseId, Set.of(channel.getId())), Map.of(), Map.of(), Set.of(courseId));
        var empty = new PresentSets(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
        var gaps = assertThatDb(() -> gapService.missingEntities(courseId, expected, empty)).hasBeenCalledTimes(7);
        assertThat(gaps).containsExactlyInAnyOrder(new MissingEntityDTO(TypeValues.COURSE, courseId, course.getTitle(), null),
                new MissingEntityDTO(TypeValues.EXERCISE, exercise.getId(), exercise.getTitle(), null),
                new MissingEntityDTO(TypeValues.LECTURE, lecture.getId(), lecture.getTitle(), null),
                new MissingEntityDTO(TypeValues.LECTURE_UNIT, text.getId(), text.getName(), lecture.getId()),
                new MissingEntityDTO(TypeValues.LECTURE_UNIT, exerciseUnit.getId(), exercise.getTitle(), lecture.getId()),
                new MissingEntityDTO(TypeValues.EXAM, exam.getId(), exam.getTitle(), null), new MissingEntityDTO(TypeValues.FAQ, faq.getId(), faq.getQuestionTitle(), null),
                new MissingEntityDTO(TypeValues.CHANNEL, channel.getId(), channel.getName(), null));

        String citations = "[cite:L:%d:::::] [cite:L:%d:::::] [cite:L:%d:::::]".formatted(exerciseUnit.getId(), text.getId(), exerciseUnit.getId());
        var metadata = assertThatDb(() -> citationService.resolveCitationInfo(citations)).hasBeenCalledTimes(1);
        assertThat(metadata).containsExactly(new IrisCitationMetaDTO(exerciseUnit.getId(), lecture.getTitle(), exercise.getTitle(), lecture.getId(), courseId),
                new IrisCitationMetaDTO(text.getId(), lecture.getTitle(), text.getName(), lecture.getId(), courseId));

        assertIndexEntry(TypeValues.COURSE, courseId, CourseSearchableEntityDTO.fromCourse(course).toPropertyMap());
        assertIndexEntry(TypeValues.EXAM, exam.getId(), ExamSearchableEntityDTO.fromExam(exam).toPropertyMap());
        assertIndexEntry(TypeValues.FAQ, faq.getId(), FaqSearchableEntityDTO.fromFaq(faq).toPropertyMap());
        assertIndexEntry(TypeValues.LECTURE, lecture.getId(), LectureSearchableEntityDTO.fromLecture(lecture).toPropertyMap());
        assertThat(resolver.resolve(TypeValues.LECTURE_UNIT, exerciseUnit.getId())).isEmpty();
    }

    @Test
    void projectsEachIndexableLectureUnitWithItsOwnContent() {
        var lecture = lectureUtilService.createLecture(courseUtilService.createCourse());
        var text = lectureUtilService.createTextUnit(lecture);
        var online = lectureUtilService.createOnlineUnit(lecture);
        var video = lectureUtilService.createAttachmentVideoUnitWithoutAttachment(lecture);
        for (LectureUnit unit : List.of(text, online, video)) {
            assertIndexEntry(TypeValues.LECTURE_UNIT, unit.getId(), LectureUnitSearchableEntityDTO.fromLectureUnit(unit).toPropertyMap());
        }
    }

    @Test
    void channelEligibilityAndVisibilityMatchEntityBasedIndexing() {
        var exercise = examUtilService.addCourseExamExerciseGroupWithOneModelingExercise();
        // Use the stored timestamp precision for both sides of the comparison.
        var exam = examRepository.findById(exercise.getExam().getId()).orElseThrow();
        var channel = conversationUtilService.createPublicChannel(exercise.getExam().getCourse(), "help");
        channel.setTopic("Topic");
        channel.setDescription("Description");
        channelRepository.save(channel);
        assertIndexEntry(TypeValues.CHANNEL, channel.getId(), ChannelSearchableEntityDTO.fromChannel(channel).toPropertyMap());

        channel.setExercise(exercise);
        channelRepository.save(channel);
        assertIndexEntry(TypeValues.CHANNEL, channel.getId(), ChannelSearchableEntityDTO.fromChannel(channel).toPropertyMap());

        channel.setExercise(null);
        channel.setExam(exam);
        channel.setIsPublic(false);
        channel.setIsCourseWide(true);
        channelRepository.save(channel);
        assertIndexEntry(TypeValues.CHANNEL, channel.getId(), ChannelSearchableEntityDTO.fromChannel(channel).toPropertyMap());

        channel.setIsCourseWide(false);
        channelRepository.save(channel);
        assertThat(resolver.resolve(TypeValues.CHANNEL, channel.getId())).isEmpty();
        channel.setIsPublic(true);
        channel.setIsArchived(true);
        channelRepository.save(channel);
        assertThat(resolver.resolve(TypeValues.CHANNEL, channel.getId())).isEmpty();
    }

    private void assertIndexEntry(String type, long id, Map<String, Object> expected) {
        var entry = assertThatDb(() -> resolver.resolve(type, id)).hasBeenCalledTimes(1).orElseThrow();
        assertThat(entry).containsAllEntriesOf(expected).hasSize(expected.size() + 2)
                .containsEntry(Properties.CHUNK_HASHES, SearchableEntityChunker.chunk(expected).stream().map(SearchableEntityChunker::hash).toList())
                .containsEntry(Properties.CHUNKER_VERSION, SearchableEntityChunker.CHUNKER_VERSION);
    }
}
