package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.hyperion.protocol.ExecutionIdentity;
import de.tum.cit.aet.artemis.hyperion.protocol.ExerciseBrief;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationAssignment;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationParameters;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationToolchain;
import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.ProviderUsageUpdate;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderUsageTransport;

final class PythonFixture {

    static final String SOLUTION = """
            def fare(stops):
                if stops < 0:
                    raise ValueError("negative distance")
                return min(12, 2 * stops)
            """;

    static final String STARTER = """
            def fare(stops):
                # TODO: calculate the capped fare.
                raise NotImplementedError
            """;

    static final String TESTS = """
            import pytest
            from assignment.tickets import fare

            def test_short_trip():
                assert fare(3) == 6

            def test_cap():
                assert fare(10) == 12

            def test_negative():
                with pytest.raises(ValueError):
                    fare(-1)
            """;

    static final List<GradedDraft.Task> TASKS = List.of(
            new GradedDraft.Task("Calculate the fare", "Implement fare(stops) in tickets.py at two euros per stop, capped at twelve.", List.of("test_short_trip", "test_cap")),
            new GradedDraft.Task("Validate distance", "Raise ValueError for a negative stop count.", List.of("test_negative")));

    static final String INTRO = "Calculate a tram fare. For example, three stops cost six euros.";

    private PythonFixture() {
    }

    static WorkspaceSnapshot template() throws IOException {
        return template("python");
    }

    static WorkspaceSnapshot template(String directory) throws IOException {
        var seed = new ArrayList<WorkspaceFile>();
        for (var entry : Map.of("exercise", "template", "solution", "solution", "test", "tests").entrySet()) {
            var root = Path.of("src/main/resources/templates", directory, entry.getKey());
            try (var files = Files.walk(root)) {
                for (Path path : files.filter(Files::isRegularFile).toList()) {
                    String relative = root.relativize(path).toString().replace('\\', '/');
                    seed.add(new WorkspaceFile(entry.getValue() + "/" + relative, Files.readAllBytes(path), Files.isExecutable(path)));
                }
            }
        }
        return new WorkspaceSnapshot(seed);
    }

    static GradedDraft draft(String solution, String starter, String tests) throws IOException {
        return PythonDraft.create(PythonDraft.scaffolding(template()), INTRO, TASKS, List.of(new PythonDraft.Module("tickets", solution, starter)), tests);
    }

    static GenerationAssignment assignment(String image) throws IOException {
        var identity = new ExecutionIdentity("job", 1, UUID.randomUUID(), "worker", UUID.randomUUID());
        var brief = new ExerciseBrief("Tram tickets", "tickets", "assignment", "", "Calculate a capped ticket price.", ExerciseBrief.Mode.GENERATE, null,
                GenerationToolchain.PYTHON_PYTEST, GenerationBuildTool.PYTEST);
        var parameters = new GenerationParameters("standard", 3, 100_000, Duration.ofMinutes(5), 128_000, "testpreset", true, "CONTINUOUS", 0.5);
        return new GenerationAssignment(identity, brief, parameters, template(), Instant.now().plusSeconds(300), image, new GradingContext(false, Set.of(), Set.of()));
    }

    static ChatResponse submission(String solution, String requestId) {
        record Arguments(String introduction, List<GradedDraft.Task> tasks, List<PythonDraft.Module> modules, String tests) {
        }
        String arguments = new JsonMapper().writeValueAsString(new Arguments(INTRO, TASKS, List.of(new PythonDraft.Module("tickets", solution, STARTER)), TESTS));
        return toolCall(requestId, arguments);
    }

    static ChatResponse text(String requestId, String content) {
        var response = ProviderUsageTransport.restore(new ProviderUsageUpdate.Call("model", requestId, 120, 45, 0L, null), "testpreset");
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(content).build())), response.getMetadata());
    }

    static ChatResponse toolCall(String requestId, String arguments) {
        var submit = new AssistantMessage.ToolCall(requestId, "function", "submit", arguments);
        var response = ProviderUsageTransport.restore(new ProviderUsageUpdate.Call("model", requestId, 120, 45, 0L, null), "testpreset");
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content("").toolCalls(List.of(submit)).build())), response.getMetadata());
    }
}
