package de.tum.cit.aet.artemis.hyperion.protocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import de.tum.cit.aet.artemis.aiworker.api.WorkerMessageCodecApi;

class WorkerMessageCodecTest {

    private static final String IMAGE = "sha256:" + "a".repeat(64);

    private final WorkerMessageCodec codec = new WorkerMessageCodec();

    private final WorkerMessageCodecApi wire = new WorkerMessageCodecApi();

    @ParameterizedTest
    @NullSource
    @EnumSource(GradingContext.Revision.class)
    void structuredRevisionScopeIsAbsentForVariantsAndSurvivesWorkerTransport(GradingContext.Revision scope) {
        var grading = new GradingContext(false, java.util.Set.of("test_fare"), java.util.Set.of(), scope);
        var payload = codec.encodePayload(grading);
        assertThat(payload.contains("revision")).isEqualTo(scope != null);
        assertThat(codec.decodePayload(payload, GradingContext.class)).isEqualTo(grading);
    }

    @Test
    void usdUsageRoundTripPreservesTheProviderAmount() {
        var update = new ProviderUsageUpdate(ProviderUsageUpdate.Kind.RESPONSE, 1, new ProviderUsageUpdate.Call("model", "request", 10, 2, null, 0d));

        assertThat(codec.decodePayload(codec.encodePayload(update), ProviderUsageUpdate.class)).isEqualTo(update);
    }

    @ParameterizedTest
    @ValueSource(strings = { "\"bad\"", "{}", "[]", "-1" })
    void malformedOptionalCostDoesNotRejectAWorkerUsageEvent(String malformed) {
        var update = codec.decodePayload("""
                {"kind":"RESPONSE","count":1,"call":{"model":"model","inputTokens":10,"outputTokens":2,
                "totalCostUsd":%s}}
                """.formatted(malformed), ProviderUsageUpdate.class);

        assertThat(update.call().inputTokens()).isEqualTo(10);
        assertThat(update.call().totalCostUsd()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "modelCalls", "toolCalls", "agentTurns", "attempts", "inputTokens", "outputTokens", "cachedInputTokens" })
    void rejectsNegativeUsageCountersOnTheWire(String field) {
        var json = completeUsageEvent();
        ((ObjectNode) json.at("/payload/usage")).put(field, -1);
        assertThatThrownBy(() -> decodeEvent(packPayload(json))).isInstanceOf(RuntimeException.class).hasMessageContaining("usage");
    }

    @Test
    void rejectsCacheHitsGreaterThanInputOnTheWire() {
        var json = completeUsageEvent();
        ((ObjectNode) json.at("/payload/usage")).put("cachedInputTokens", 11);
        assertThatThrownBy(() -> decodeEvent(packPayload(json))).isInstanceOf(RuntimeException.class).hasMessageContaining("usage");
    }

    @Test
    void acceptsZeroUsageAndFullyCachedInput() {
        var json = completeUsageEvent();
        ((ObjectNode) json.at("/payload/usage")).put("cachedInputTokens", 10);
        assertThat(decodeEvent(packPayload(json)).output().usage().cachedInputTokens()).isEqualTo(10);
        ((ObjectNode) json.at("/payload/usage")).put("inputTokens", 0).put("cachedInputTokens", 0);
        assertThat(decodeEvent(packPayload(json)).output().usage().inputTokens()).isZero();
    }

    private ObjectNode completeUsageEvent() {
        var id = identity();
        var usage = new GenerationUsage(0, 0, 0, 0, 10, 0, 0, true, List.of(), List.of(), true);
        var output = new GenerationOutput(new WorkspaceSnapshot(List.of()), new VerificationResult(false, false, false, 0, List.of()), null, new SpecFidelityReport(List.of()),
                "RUN_FAILED", usage, GenerationOutput.AccountingState.COMPLETE, "standard");
        var event = new WorkerEvent(WorkerCommand.PROTOCOL_VERSION, id.workerId(), id.workerIncarnation(), 1, Instant.now(), WorkerEvent.Type.FINISHED, id, false, IMAGE, null,
                null, output);
        return expandPayload(encode(event));
    }

    @ParameterizedTest
    @ValueSource(strings = { "standard", "" })
    @NullSource
    void commandRoundTripPreservesEmptyFilesBinaryWrappersAndDurations(String effortProfile) {
        var identity = identity();
        var seed = new WorkspaceSnapshot(List.of(new WorkspaceFile("tests/gradle/wrapper/gradle-wrapper.jar", new byte[] { -1, 0, 42 }, false),
                new WorkspaceFile("template/src/.gitkeep", new byte[0], false), new WorkspaceFile("tests/gradlew", new byte[] { 35, 33 }, true)));
        var parameters = new GenerationParameters(effortProfile, 10, 100_000, Duration.ofMinutes(5), 128_000, "testpreset", true, "CONTINUOUS", 0.5, "repairpreset");
        var assignment = new GenerationAssignment(identity, new ExerciseBrief("Stack", "stack", "de.example", null, "Create a stack", ExerciseBrief.Mode.GENERATE), parameters,
                seed, Instant.parse("2026-09-08T12:00:00Z"), IMAGE, new GradingContext(true, java.util.Set.of("testPush"), java.util.Set.of("testPush")));
        var command = new WorkerCommand(WorkerCommand.PROTOCOL_VERSION, WorkerCommand.Type.START, identity, assignment);
        var decoded = wire.decodeCommand(wire.encode(codec.toWire(command)));
        assertThat(WorkerMessageCodec.fromWire(decoded.identity())).isEqualTo(identity);
        assertThat(codec.decodeAssignment(decoded.assignment())).isEqualTo(assignment);
    }

    @ParameterizedTest
    @ValueSource(strings = { "standard", "" })
    @NullSource
    void outcomeRoundTripPreservesReviewSemantics(String effortProfile) {
        var id = identity();
        var output = new GenerationOutput(new WorkspaceSnapshot(List.of()), new VerificationResult(false, false, false, 0, List.of("No verified candidate")), null,
                new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, "Contradiction", "Review edge cases"))), "RUN_FAILED",
                null, GenerationOutput.AccountingState.INCOMPLETE, effortProfile);
        var event = new WorkerEvent(WorkerCommand.PROTOCOL_VERSION, id.workerId(), id.workerIncarnation(), 1, Instant.now(), WorkerEvent.Type.FINISHED, id, false, IMAGE, null,
                null, output);
        assertThat(decodeEvent(encode(event))).isEqualTo(event);
    }

    @ParameterizedTest
    @ValueSource(strings = { "standard", "" })
    @NullSource
    void outcomeRoundTripPreservesEmptyNestedDiagnostics(String effortProfile) {
        var id = identity();
        var output = new GenerationOutput(new WorkspaceSnapshot(List.of()),
                new VerificationResult(false, false, false, 0, List.of("No verified candidate"), List.of(new VerificationResult.TestFailureEvidence("", ""))), null,
                new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, "", ""))), "RUN_FAILED", null,
                GenerationOutput.AccountingState.INCOMPLETE, effortProfile);
        var event = new WorkerEvent(WorkerCommand.PROTOCOL_VERSION, id.workerId(), id.workerIncarnation(), 1, Instant.now(), WorkerEvent.Type.FINISHED, id, false, IMAGE, null,
                null, output);
        assertThat(decodeEvent(encode(event))).isEqualTo(event);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void heartbeatRoundTripPreservesIdleAndOccupiedCapacity(boolean occupied) {
        var id = identity();
        var event = new WorkerEvent(WorkerCommand.PROTOCOL_VERSION, id.workerId(), id.workerIncarnation(), 1, Instant.now(), WorkerEvent.Type.HEARTBEAT, null, true, IMAGE, null,
                null, null).withCapacity(new WorkerCapacity(4, occupied ? List.of(id) : List.of()));
        assertThat(decodeEvent(encode(event))).isEqualTo(event);
    }

    @Test
    void rejectsUnknownFieldsAndDuplicateKeys() {
        String command = encode(new WorkerCommand(WorkerCommand.PROTOCOL_VERSION, WorkerCommand.Type.CANCEL, identity(), null));
        assertThatThrownBy(() -> wire.decodeCommand(command.replaceFirst("\\{", "{\"shell\":\"execute on host\","))).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> wire.decodeCommand(command.replaceFirst("\\{", "{\"protocolVersion\":2,"))).isInstanceOf(RuntimeException.class);
    }

    @Test
    void rejectsUnsupportedProtocolVersionsBeforeDispatch() {
        String command = encode(new WorkerCommand(WorkerCommand.PROTOCOL_VERSION, WorkerCommand.Type.CANCEL, identity(), null));
        assertThatThrownBy(() -> wire.decodeCommand(command.replace("\"protocolVersion\":" + WorkerCommand.PROTOCOL_VERSION, "\"protocolVersion\":99")))
                .isInstanceOf(RuntimeException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "type", "identity" })
    void rejectsMissingAndNullCommandAuthority(String field) {
        var mapper = new JsonMapper();
        var command = (ObjectNode) mapper.readTree(encode(new WorkerCommand(WorkerCommand.PROTOCOL_VERSION, WorkerCommand.Type.CANCEL, identity(), null)));
        command.putNull(field);
        assertThatThrownBy(() -> wire.decodeCommand(mapper.writeValueAsString(command))).isInstanceOf(RuntimeException.class);
        command.remove(field);
        assertThatThrownBy(() -> wire.decodeCommand(mapper.writeValueAsString(command))).isInstanceOf(RuntimeException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "executionId", "workerIncarnation" })
    void rejectsMissingAndNullExecutionAuthority(String field) {
        var mapper = new JsonMapper();
        var command = (ObjectNode) mapper.readTree(encode(new WorkerCommand(WorkerCommand.PROTOCOL_VERSION, WorkerCommand.Type.CANCEL, identity(), null)));
        var identity = (ObjectNode) command.get("identity");
        identity.putNull(field);
        assertThatThrownBy(() -> wire.decodeCommand(mapper.writeValueAsString(command))).isInstanceOf(RuntimeException.class);
        identity.remove(field);
        assertThatThrownBy(() -> wire.decodeCommand(mapper.writeValueAsString(command))).isInstanceOf(RuntimeException.class);
    }

    @Test
    void findingLocationsRoundTripAndUnlocatedFindingsKeepTheirWireShape() {
        var id = identity();
        var located = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE, "Survivor", "Add a test",
                new SpecFidelityReport.Location(SpecFidelityReport.Location.Repository.SOLUTION, "src/de/test/Sorter.java", 4, 6));
        var unlocated = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, "Contradiction", "Review edge cases");
        var output = new GenerationOutput(new WorkspaceSnapshot(List.of()), new VerificationResult(false, false, false, 0, List.of()), null,
                new SpecFidelityReport(List.of(located, unlocated)), "RUN_FAILED", null, GenerationOutput.AccountingState.INCOMPLETE, "standard");
        var event = new WorkerEvent(WorkerCommand.PROTOCOL_VERSION, id.workerId(), id.workerIncarnation(), 1, Instant.now(), WorkerEvent.Type.FINISHED, id, false, IMAGE, null,
                null, output);

        assertThat(decodeEvent(encode(event))).isEqualTo(event);
        var json = expandPayload(encode(event));
        assertThat(json.at("/payload/review/findings/0/location/path").asString()).isEqualTo("src/de/test/Sorter.java");
        assertThat(json.at("/payload/review/findings/1").has("location")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void rejectsMissingOrNullFindingKindBeforeReviewEvaluation(boolean omitted) {
        var id = identity();
        var output = new GenerationOutput(new WorkspaceSnapshot(List.of()), new VerificationResult(false, false, false, 0, List.of()), null,
                new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, "", ""))), "RUN_FAILED", null,
                GenerationOutput.AccountingState.INCOMPLETE, "standard");
        var event = new WorkerEvent(WorkerCommand.PROTOCOL_VERSION, id.workerId(), id.workerIncarnation(), 1, Instant.now(), WorkerEvent.Type.FINISHED, id, false, IMAGE, null,
                null, output);
        var mapper = new JsonMapper();
        var json = expandPayload(encode(event));
        var finding = (ObjectNode) json.at("/payload/review/findings/0");
        if (omitted) {
            finding.remove("kind");
        }
        else {
            finding.putNull("kind");
        }
        assertThatThrownBy(() -> decodeEvent(packPayload(json))).isInstanceOf(RuntimeException.class).hasMessageContaining("kind");
    }

    private static ExecutionIdentity identity() {
        return new ExecutionIdentity("job", 1, UUID.randomUUID(), "worker-1", UUID.randomUUID());
    }

    @Test
    void emptyBriefValuesRoundTripWithoutChangingMeaning() {
        var mapper = new JsonMapper();
        var brief = new ExerciseBrief("", "", "de.example", "", "", ExerciseBrief.Mode.ADAPT);
        assertThat(mapper.readValue(mapper.writeValueAsString(brief), ExerciseBrief.class)).isEqualTo(brief);
        var output = new GenerationOutput(new WorkspaceSnapshot(List.of()), new VerificationResult(false, false, false, 0, List.of()), null, new SpecFidelityReport(List.of()), "",
                null, GenerationOutput.AccountingState.INCOMPLETE, "");
        assertThat(mapper.readValue(mapper.writeValueAsString(output), GenerationOutput.class)).isEqualTo(output);
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "my-package", "my::namespace", "de.class" })
    void namespaceSyntaxBelongsToTheToolchain(String namespace) {
        var brief = new ExerciseBrief("Title", "short", namespace, null, "prompt", ExerciseBrief.Mode.GENERATE, new GenerationToolchain("python-pytest"));
        var mapper = new JsonMapper();
        assertThat(mapper.readValue(mapper.writeValueAsString(brief), ExerciseBrief.class)).isEqualTo(brief);
    }

    @Test
    void buildToolDefaultsToGradleAndOnlyMavenReachesTheWire() {
        var mapper = new JsonMapper();
        var gradle = new ExerciseBrief("Title", "short", "de.example", null, "prompt", ExerciseBrief.Mode.GENERATE, null, GenerationToolchain.JAVA_GRADLE,
                GenerationBuildTool.GRADLE);
        // A Gradle brief serializes exactly as before Maven support, so a peer without the field still accepts it.
        assertThat(mapper.writeValueAsString(gradle)).doesNotContain("buildTool")
                .isEqualTo(mapper.writeValueAsString(new ExerciseBrief("Title", "short", "de.example", null, "prompt", ExerciseBrief.Mode.GENERATE)));
        assertThat(mapper.readValue(mapper.writeValueAsString(gradle), ExerciseBrief.class).resolvedBuildTool()).isEqualTo(GenerationBuildTool.GRADLE);

        var maven = new ExerciseBrief("Title", "short", "de.example", null, "prompt", ExerciseBrief.Mode.GENERATE, null, GenerationToolchain.JAVA_GRADLE,
                GenerationBuildTool.MAVEN);
        assertThat(mapper.writeValueAsString(maven)).contains("\"buildTool\":\"MAVEN\"");
        assertThat(mapper.readValue(mapper.writeValueAsString(maven), ExerciseBrief.class).resolvedBuildTool()).isEqualTo(GenerationBuildTool.MAVEN);
    }

    @Test
    void wireBriefMustIdentifyItsToolchain() {
        var mapper = new JsonMapper();
        var brief = new ExerciseBrief("Title", "short", "de.example", null, "prompt", ExerciseBrief.Mode.GENERATE);
        var tree = (tools.jackson.databind.node.ObjectNode) mapper.readTree(mapper.writeValueAsString(brief));
        tree.remove("toolchain");
        assertThatThrownBy(() -> mapper.treeToValue(tree, ExerciseBrief.class)).isInstanceOf(RuntimeException.class);
    }

    private String encode(WorkerCommand command) {
        return wire.encode(codec.toWire(command));
    }

    private String encode(WorkerEvent event) {
        return wire.encode(codec.toWire(event));
    }

    private WorkerEvent decodeEvent(String encoded) {
        return codec.fromWire(wire.decodeEvent(encoded));
    }

    private ObjectNode expandPayload(String encoded) {
        var mapper = new JsonMapper();
        var envelope = (ObjectNode) mapper.readTree(encoded);
        envelope.set("payload", mapper.readTree(envelope.get("payload").asString()));
        return envelope;
    }

    private String packPayload(ObjectNode expanded) {
        var envelope = expanded.deepCopy();
        envelope.put("payload", envelope.get("payload").toString());
        return envelope.toString();
    }

}
