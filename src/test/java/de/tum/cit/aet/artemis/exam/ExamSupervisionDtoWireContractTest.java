package de.tum.cit.aet.artemis.exam;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeType;

import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.supervision.SeatingPlanIdentifier;
import de.tum.cit.aet.artemis.exam.domain.supervision.ToiletSignStatus;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionContextDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionSeatingPlanDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignBoardDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignStatusUpdateDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignSyncedRoomsDTO;
import de.tum.cit.aet.artemis.exam.service.ExamRoomDistributionService;
import de.tum.cit.aet.artemis.exam.service.ExamRoomService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamRoomTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamRoomZipFiles;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

/**
 * Pins the JSON of the exam supervision endpoints to the samples in {@code test-data/exam-supervision/contract}, which the web client and the
 * iPad app are built against. Every field of a response is filled, because empty fields are left out of the JSON and would hide a missing key.
 * A response and its sample have to contain the same keys with the same JSON types.
 */
class ExamSupervisionDtoWireContractTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "examsupervisionwire";

    private static final String SAMPLE_DIRECTORY = "test-data/exam-supervision/contract/";

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ExamRoomTestRepository examRoomRepository;

    @Autowired
    private ExamRoomService examRoomService;

    @Autowired
    private ExamRoomDistributionService examRoomDistributionService;

    @Autowired
    private FeatureToggleService featureToggleService;

    private Course course;

    private Exam exam;

    private long seatedRoomId;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 3, 1, 1, 1);
        course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exam = examUtilService.addExam(course);
        examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, 3);
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileFourExamRooms);
        List<Long> roomIds = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of("0101.02.179", "5602.EG.001")).stream().sorted().toList();
        examRoomDistributionService.distributeRegisteredStudents(exam.getId(), roomIds, true, 0.0);
        // the distribution fills the rooms in the given order, so all students sit in the first one
        seatedRoomId = roomIds.getFirst();
        featureToggleService.enableFeature(Feature.ExamSupervision);
    }

    @AfterEach
    void tearDown() {
        featureToggleService.disableFeature(Feature.ExamSupervision);
        examRoomRepository.deleteAll();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldMatchSampleWhenContextIsRequested() throws Exception {
        JsonNode response = getJson("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/supervision");
        JsonNode sample = readSample("context.json");

        assertThat(shapeOf(response)).isEqualTo(shapeOf(sample));
        assertThat(jsonMapper.treeToValue(sample, ExamSupervisionContextDTO.class).rooms()).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldMatchSampleWhenSeatingPlanIsRequested() throws Exception {
        JsonNode response = getJson("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/supervision/rooms/" + seatedRoomId + "/seating-plan?identifier=NAME");
        JsonNode sample = readSample("seating-plan.json");

        assertThat(shapeOf(response)).isEqualTo(shapeOf(sample));
        assertThat(jsonMapper.treeToValue(sample, ExamSupervisionSeatingPlanDTO.class).identifier()).isEqualTo(SeatingPlanIdentifier.NAME);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldMatchSampleWhenToiletSignsAreRequested() throws Exception {
        String toiletSigns = "/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/supervision/toilet-signs";
        List<Long> roomIds = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of("0101.02.179", "5602.EG.001")).stream().sorted().toList();
        ExamToiletSignBoardDTO board = request.get(toiletSigns, HttpStatus.OK, ExamToiletSignBoardDTO.class);
        request.put(toiletSigns + "/rooms/" + roomIds.getFirst() + "/synced-rooms",
                new ExamToiletSignSyncedRoomsDTO(List.of(roomIds.getLast()), board.generation(), board.revision()), HttpStatus.OK);
        request.put(toiletSigns + "/rooms/" + roomIds.getFirst() + "/status", new ExamToiletSignStatusUpdateDTO(ToiletSignStatus.OCCUPIED), HttpStatus.OK);

        JsonNode response = getJson(toiletSigns);
        JsonNode sample = readSample("toilet-signs.json");

        assertThat(shapeOf(response)).isEqualTo(shapeOf(sample));
        assertThat(jsonMapper.treeToValue(sample, ExamToiletSignBoardDTO.class).groups().getFirst().status()).isEqualTo(ToiletSignStatus.OCCUPIED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldSendEmptyGroupsWhenToiletSignsOfExamWithoutRoomsAreRequested() throws Exception {
        Exam examWithoutRooms = examUtilService.addExam(course);

        JsonNode response = getJson("/api/exam/courses/" + course.getId() + "/exams/" + examWithoutRooms.getId() + "/supervision/toilet-signs");

        assertThat(response.get("groups").isArray()).isTrue();
        assertThat(response.get("groups")).isEmpty();
    }

    private JsonNode getJson(String url) throws Exception {
        return jsonMapper.readTree(request.get(url, HttpStatus.OK, String.class));
    }

    private JsonNode readSample(String fileName) throws IOException {
        try (InputStream sample = new ClassPathResource(SAMPLE_DIRECTORY + fileName).getInputStream()) {
            return jsonMapper.readTree(sample);
        }
    }

    /**
     * Maps every path of a JSON document to the type of its value. The elements of an array share the path {@code name[]}.
     */
    private static Map<String, JsonNodeType> shapeOf(JsonNode document) {
        Map<String, JsonNodeType> shape = new TreeMap<>();
        collectShape("$", document, shape);
        return shape;
    }

    private static void collectShape(String path, JsonNode node, Map<String, JsonNodeType> shape) {
        shape.put(path, node.getNodeType());
        if (node.isObject()) {
            node.properties().forEach(property -> collectShape(path + "." + property.getKey(), property.getValue(), shape));
        }
        else if (node.isArray()) {
            node.forEach(element -> collectShape(path + "[]", element, shape));
        }
    }
}
