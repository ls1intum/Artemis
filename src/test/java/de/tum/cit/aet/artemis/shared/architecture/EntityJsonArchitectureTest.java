package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.MappedSuperclass;

import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnitAccess;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.security.websocket.WebsocketDestination;
import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.quiz.domain.AnswerOption;

/**
 * Keeps entities out of websocket messages and out of every JSON document that the server writes or reads itself.
 * <p>
 * An entity carries whatever its associations happen to have loaded, including fields that the recipient must not see, and its JSON changes with every refactoring of the data
 * model. A DTO names what is sent. {@code AbstractModuleEntityUsageArchitectureTest} enforces the same for the REST controllers.
 * <p>
 * The rules check the type of the value at each call, see {@link PassedTypes}, and everything that this type contains. They cannot look into a value that is declared as
 * {@code Object}, such as the values of a {@code Map<String, Object>}: prefer a record.
 */
class EntityJsonArchitectureTest extends AbstractArchitectureTest {

    /** The classes that pass on a value whose type their code does not name, with the reason why it is no entity. */
    private static final Map<String, String> CHECKED_BY_HAND = Map.of(//
            "ScorePageService", "stores the rows of a score page, which its callers name with the class of a DTO", //
            "AgentMcpService", "reads the arguments of a tool into the record that the tool declares", //
            "HyperionStructuredOutputs", "reads the answer of a language model into the record that its callers name", //
            "SearchableEntityContentHasher", "writes a flat map of plain values, sorted by key", //
            "SearchableEntityWeaviateService", "writes a flat map of plain values, sorted by key", //
            "Lti13LaunchRequest", "converts a claim that the learning platform sent", //
            "PublicProgrammingExerciseResultResource", "converts the request body that the build server sent");

    /**
     * Only {@link DomainObject} keeps an annotation, because JSON columns need it: the values inside these columns, such as an {@link AnswerOption}, inherit
     * {@code @JsonInclude} from it.
     */
    @Test
    void entitiesHaveNoJsonAnnotations() {
        Set<String> annotatedEntities = productionClasses.stream().filter(type -> isEntity(type.reflect()) || type.isAnnotatedWith(Embeddable.class))
                .filter(EntityJsonArchitectureTest::hasJsonAnnotations).map(JavaClass::getSimpleName).collect(Collectors.toSet());
        assertThat(annotatedEntities).as("An entity never becomes JSON, so its JSON annotations have no effect. Put them on the DTO.").containsExactly("DomainObject");
    }

    @Test
    void websocketMessagesContainNoEntities() {
        assertThat(violations(productionClasses, EntityJsonArchitectureTest::websocketPayload))
                .as("A websocket message is built from a DTO, which names what the subscribers receive. See the websocket guideline.").isEmpty();
    }

    @Test
    void jsonIsNotWrittenFromEntities() {
        assertThat(violations(productionClasses, EntityJsonArchitectureTest::writtenValue))
                .as("JSON is written from a record, which names what it contains. See the REST API guideline.").isEmpty();
    }

    @Test
    void jsonIsNotReadIntoEntities() {
        assertThat(violations(productionClasses, EntityJsonArchitectureTest::typeToRead))
                .as("JSON is read into a record, and only the values that the sender may set are copied to an entity. See the REST API guideline.").isEmpty();
    }

    @Test
    void testsReadResponsesIntoDtos() {
        assertThat(entitiesInTests(EntityJsonArchitectureTest::testResponseType))
                .as("A test reads a response into the DTO that the server sends, so that it no longer compiles when the DTO changes.").isEmpty();
    }

    @Test
    void testsSendDtos() {
        assertThat(entitiesInTests(EntityJsonArchitectureTest::testRequestBody)).as("A test sends the DTO that the server reads.").isEmpty();
    }

    @Test
    void everyClassCheckedByHandStillNeedsIt() {
        Set<String> unknown = Stream
                .<ToIntFunction<JavaCodeUnitAccess<?>>>of(EntityJsonArchitectureTest::websocketPayload, EntityJsonArchitectureTest::writtenValue,
                        EntityJsonArchitectureTest::typeToRead)
                .flatMap(rule -> PassedTypes.of(productionClasses, rule).stream()).filter(argument -> !argument.known()).map(argument -> argument.caller().getSimpleName())
                .collect(Collectors.toSet());
        assertThat(unknown).containsAll(CHECKED_BY_HAND.keySet());
    }

    @Test
    void theRulesFindEveryEntityInTheExamples() {
        JavaClasses examples = new ClassFileImporter().importClasses(EntityExamples.class);
        assertThat(violations(examples, EntityJsonArchitectureTest::websocketPayload)).hasSize(11).allMatch(violation -> violation.contains("passes an entity"));
        assertThat(violations(examples, EntityJsonArchitectureTest::writtenValue)).hasSize(3).allMatch(violation -> violation.contains("passes an entity"));
        assertThat(violations(examples, EntityJsonArchitectureTest::typeToRead)).hasSize(5).allMatch(violation -> violation.contains("passes an entity"));
    }

    @Test
    void theRulesAcceptDtosAndReportWhatTheyCannotSee() {
        JavaClasses examples = new ClassFileImporter().importClasses(DtoExamples.class, UnknownExamples.class);
        assertThat(violations(examples, EntityJsonArchitectureTest::websocketPayload)).hasSize(2)
                .allMatch(violation -> violation.contains("UnknownExamples") && violation.contains("unknown type"));
    }

    private static boolean hasJsonAnnotations(JavaClass entity) {
        return entity.getDirectDependenciesFromSelf().stream()
                .anyMatch(dependency -> dependency.getTargetClass().getPackageName().matches("com\\.fasterxml\\.jackson\\.annotation|tools\\.jackson\\.databind\\.annotation"));
    }

    /** The payload is the last argument of each method that sends a message. */
    private static int websocketPayload(JavaCodeUnitAccess<?> call) {
        boolean sends = call.getTargetOwner().isEquivalentTo(WebsocketMessagingService.class) && call.getName().matches("sendMessage|sendMessageToUser|relayMessage");
        return sends ? lastArgument(call) : -1;
    }

    /** The value is the last argument when Jackson writes it, and the first one when Jackson converts it or an HTTP client sends it. */
    private static int writtenValue(JavaCodeUnitAccess<?> call) {
        if (isJackson(call) && call.getName().startsWith("writeValue")) {
            return lastArgument(call);
        }
        boolean converts = isJackson(call) && call.getName().equals("convertValue");
        boolean sends = call.getTargetOwner().isEquivalentTo(RestClient.RequestBodySpec.class) && call.getName().equals("body");
        return converts || sends ? 0 : -1;
    }

    /** The type is the last argument of each method that reads JSON or prepares to read it, also when an HTTP client reads the response. */
    private static int typeToRead(JavaCodeUnitAccess<?> call) {
        boolean reads = isJackson(call) && call.getName().matches("readValue|convertValue|readerFor|readerForListOf|forType|construct.*Type");
        boolean receives = call.getTargetOwner().isEquivalentTo(RestClient.ResponseSpec.class) && call.getName().matches("body|toEntity");
        return reads || receives ? lastArgument(call) : -1;
    }

    private static int testResponseType(JavaCodeUnitAccess<?> call) {
        return isTestRequest(call) ? positionOf(call, Class.class, TypeReference.class) : typeToRead(call);
    }

    private static int testRequestBody(JavaCodeUnitAccess<?> call) {
        return isTestRequest(call) ? positionOf(call, Object.class) : writtenValue(call);
    }

    private static boolean isTestRequest(JavaCodeUnitAccess<?> call) {
        return call.getTargetOwner().isEquivalentTo(RequestUtilService.class) && !call.getOriginOwner().isEquivalentTo(RequestUtilService.class);
    }

    private static int positionOf(JavaCodeUnitAccess<?> call, Class<?>... types) {
        List<JavaClass> parameters = call.getTarget().getRawParameterTypes();
        for (int position = parameters.size() - 1; position >= 0; position--) {
            if (Stream.of(types).anyMatch(parameters.get(position)::isEquivalentTo)) {
                return position;
            }
        }
        return -1;
    }

    private static boolean isJackson(JavaCodeUnitAccess<?> call) {
        return call.getTargetOwner().getName().matches("(tools|com\\.fasterxml)\\.jackson\\..*");
    }

    private static int lastArgument(JavaCodeUnitAccess<?> call) {
        return call.getTarget().getRawParameterTypes().size() - 1;
    }

    private static List<String> violations(JavaClasses classes, ToIntFunction<JavaCodeUnitAccess<?>> inspectedArgument) {
        return PassedTypes.of(classes, inspectedArgument).stream().flatMap(argument -> violation(argument).stream()).distinct().sorted().toList();
    }

    /** Tests also pass values of an unknown type, such as invalid request bodies, so only the entities are reported. The examples in this class are left out. */
    private static List<String> entitiesInTests(ToIntFunction<JavaCodeUnitAccess<?>> inspectedArgument) {
        return violations(testClasses, inspectedArgument).stream().filter(violation -> violation.contains(" passes an entity: "))
                .filter(violation -> !violation.startsWith(EntityJsonArchitectureTest.class.getName())).toList();
    }

    private static Optional<String> violation(PassedTypes.Argument argument) {
        String location = "%s:%d %s".formatted(argument.caller().getName(), argument.line(), argument.method());
        Optional<String> entity = argument.classes().stream().flatMap(type -> findEntity(type, type.getSimpleName(), new HashSet<>()).stream()).findFirst();
        if (entity.isPresent()) {
            return Optional.of(location + " passes an entity: " + entity.get());
        }
        if (!argument.known() && !CHECKED_BY_HAND.containsKey(argument.caller().getSimpleName())) {
            return Optional.of(location + " passes a value of an unknown type: assign it to a variable that declares the type, or explain in CHECKED_BY_HAND why it is no entity");
        }
        return Optional.empty();
    }

    /** Looks for an entity in a type, in the own and inherited fields of an Artemis class and in its subclasses, and describes the way to it. */
    private static Optional<String> findEntity(Class<?> type, String path, Set<Class<?>> visited) {
        if (type.isArray()) {
            return findEntity(type.getComponentType(), path, visited);
        }
        if (isEntity(type)) {
            return Optional.of(path);
        }
        if (type.isEnum() || !allClasses.contain(type) || !visited.add(type)) {
            return Optional.empty();
        }
        Stream<Optional<String>> inFields = Stream.<Class<?>>iterate(type, current -> current != null && allClasses.contain(current), Class::getSuperclass)
                .flatMap(current -> Stream.of(current.getDeclaredFields())).filter(field -> !Modifier.isStatic(field.getModifiers()))
                .flatMap(field -> PassedTypes.classesIn(field.getGenericType()).stream().map(content -> findEntity(content, describe(path, field, content), visited)));
        Stream<Optional<String>> inSubclasses = allClasses.get(type).getAllSubclasses().stream().map(JavaClass::reflect)
                .map(subclass -> findEntity(subclass, path + " > " + subclass.getSimpleName(), visited));
        return Stream.concat(inFields, inSubclasses).flatMap(Optional::stream).findFirst();
    }

    /** A class that only inherits from a mapped superclass is no entity: the content of a JSON column takes its id from {@code DomainObject}. */
    private static boolean isEntity(Class<?> type) {
        boolean inheritsFromEntity = Stream.<Class<?>>iterate(type, current -> current != null, Class::getSuperclass)
                .anyMatch(current -> current.isAnnotationPresent(Entity.class));
        return inheritsFromEntity || type.isAnnotationPresent(MappedSuperclass.class);
    }

    private static String describe(String path, Field field, Class<?> content) {
        return "%s.%s (%s)".formatted(path, field.getName(), content.getSimpleName());
    }

    private record TitleDTO(String title) {
    }

    private record WrapperDTO(List<Exercise> exercises) {
    }

    private static class Parent {

        private Exercise exercise;
    }

    private static class Child extends Parent {
    }

    /** Never executed: each call passes an entity in a different way. */
    private abstract static class EntityExamples {

        private WebsocketMessagingService service;

        private WebsocketDestination destination;

        private JsonMapper mapper;

        private Exercise field;

        void send(Exercise exercise, List<Exercise> exercises, boolean first) {
            service.sendMessage(destination, field);
            service.sendMessage(destination, exercises);
            service.sendMessage(destination, new WrapperDTO(exercises));
            service.sendMessage(destination, Map.of("exercise", exercise));
            service.sendMessage(destination, exercises.stream().filter(Exercise::isExamExercise).toList());
            service.sendMessage(destination, first ? new TitleDTO(exercise.getTitle()) : exercise);
            exercises.forEach(each -> service.sendMessage(destination, each));
            forward("login", exercise);
            service.sendMessage(destination, new Child());
            List<?> wildcard = List.of(exercise);
            service.sendMessage(destination, wildcard);
            List raw = List.of(exercise);
            service.sendMessage(destination, raw);
        }

        private void forward(String login, Object payload) {
            service.sendMessageToUser(login, null, payload);
        }

        void write(Exercise exercise, List<Exercise> exercises, RestClient.RequestBodySpec request) {
            mapper.writeValueAsString(exercise);
            mapper.convertValue(exercises, List.class);
            request.body(exercise);
        }

        void read(String json, RestClient.ResponseSpec response) {
            response.body(Exercise.class);
            response.toEntity(new ParameterizedTypeReference<List<Exercise>>() {
            });
            mapper.readValue(json, Exercise.class);
            mapper.readValue(json, new TypeReference<List<Exercise>>() {
            });
            mapper.getTypeFactory().constructCollectionType(List.class, Exercise.class);
        }
    }

    /** Never executed: a DTO may be made from an entity. */
    private abstract static class DtoExamples {

        void send(WebsocketMessagingService service, WebsocketDestination destination, Exercise exercise, List<Exercise> exercises) {
            service.sendMessage(destination, "");
            service.sendMessage(destination, exercise.getId());
            service.sendMessage(destination, new TitleDTO(exercise.getTitle()));
            service.sendMessage(destination, exercises.stream().map(each -> new TitleDTO(each.getTitle())).toList());
        }
    }

    /** Never executed: nobody can tell from the code what these calls pass. */
    private abstract static class UnknownExamples {

        abstract Object load();

        void send(WebsocketMessagingService service, WebsocketDestination destination) {
            service.sendMessage(destination, load());
        }

        void forward(WebsocketMessagingService service, WebsocketDestination destination, Object payload) {
            service.sendMessage(destination, payload);
        }
    }
}
