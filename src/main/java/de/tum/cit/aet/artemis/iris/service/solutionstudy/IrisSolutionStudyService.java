package de.tum.cit.aet.artemis.iris.service.solutionstudy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageContent;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionStudyExercise;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionStudyParticipant;
import de.tum.cit.aet.artemis.iris.dto.export.IrisMessageExportDTO;
import de.tum.cit.aet.artemis.iris.dto.export.IrisSolutionStudyChatExportDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSolutionStudyExerciseRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSolutionStudyParticipantRepository;

/**
 * The Iris solution study of an exercise: which exercises take part, the group of each student a tutor started, and the export and removal of its data when
 * the instructor ends it. A student without a group gets the usual Iris, also in a study exercise.
 */
@Lazy
@Service
@Conditional(IrisEnabled.class)
public class IrisSolutionStudyService {

    private final IrisSolutionStudyExerciseRepository studyExerciseRepository;

    private final IrisSolutionStudyParticipantRepository participantRepository;

    private final IrisChatSessionRepository irisChatSessionRepository;

    private final JsonMapper jsonMapper;

    public IrisSolutionStudyService(IrisSolutionStudyExerciseRepository studyExerciseRepository, IrisSolutionStudyParticipantRepository participantRepository,
            IrisChatSessionRepository irisChatSessionRepository, JsonMapper jsonMapper) {
        this.studyExerciseRepository = studyExerciseRepository;
        this.participantRepository = participantRepository;
        this.irisChatSessionRepository = irisChatSessionRepository;
        this.jsonMapper = jsonMapper;
    }

    public boolean isStudyExercise(long exerciseId) {
        return studyExerciseRepository.existsByExerciseId(exerciseId);
    }

    /**
     * Makes an exercise part of the study.
     *
     * @param exerciseId the exercise
     */
    public void addExercise(long exerciseId) {
        if (isStudyExercise(exerciseId)) {
            return;
        }
        var study = new IrisSolutionStudyExercise();
        study.setExerciseId(exerciseId);
        studyExerciseRepository.save(study);
    }

    /**
     * Assigns a student a tutor started the study exercise for to a group, once: a later start keeps the group. The group follows from a hash of the
     * student's login and the start time, so the groups need not be equally large.
     *
     * @param exerciseId the study exercise
     * @param userId     the student
     * @param login      the student's login
     */
    public void assignGroup(long exerciseId, long userId, String login) {
        var study = studyExerciseRepository.findByExerciseId(exerciseId).orElseThrow();
        if (participantRepository.existsByStudyExerciseIdAndUserId(study.getId(), userId)) {
            return;
        }
        var assignedAt = Instant.now();
        var group = Math.floorMod(Objects.hash(login, assignedAt), 2) == 0 ? IrisSolutionGroup.OFFER : IrisSolutionGroup.CONTROL;
        try {
            participantRepository.save(new IrisSolutionStudyParticipant(study.getId(), userId, group, assignedAt));
        }
        catch (DataIntegrityViolationException e) {
            // Another tutor started the same student at the same time and assigned the group already.
        }
    }

    /**
     * The group of a chat's student, which decides whether the chat has the solution workflow and whether it offers solutions.
     *
     * @param session the chat
     * @return the group when the chat is about a study exercise a tutor started for its student, otherwise null and Iris tutors as usual
     */
    public @Nullable IrisSolutionGroup groupOf(IrisChatSession session) {
        boolean exerciseChat = session.getMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT || session.getMode() == IrisChatMode.TEXT_EXERCISE_CHAT;
        return exerciseChat ? groupOf(session.getEntityId(), session.getUserId()) : null;
    }

    public @Nullable IrisSolutionGroup groupOf(long exerciseId, long userId) {
        return participantRepository.findGroup(exerciseId, userId).orElse(null);
    }

    /**
     * Exports the study of an exercise for the evaluation: the groups and the Iris chats of the exercise since each student's start. Students appear under a
     * number in the order they were started, the same in both files.
     *
     * @param exerciseId the study exercise
     * @param chatMode   the chat mode of the exercise's chats
     * @return a ZIP file with {@code groups.csv} and {@code chats.json}
     */
    public byte[] export(long exerciseId, IrisChatMode chatMode) {
        var study = studyExerciseRepository.findByExerciseId(exerciseId).orElseThrow();
        var participants = participantRepository.findAllByStudyExerciseIdOrderByIdAsc(study.getId());
        var groups = new StringBuilder("participant,group,assigned_at\n");
        var chats = new ArrayList<IrisSolutionStudyChatExportDTO>();
        for (int i = 0; i < participants.size(); i++) {
            var participant = participants.get(i);
            int number = i + 1;
            groups.append(number).append(',').append(participant.getGroup()).append(',').append(participant.getAssignedAt()).append('\n');
            var sessions = irisChatSessionRepository.findByEntityIdAndChatModeAndUserIdOrderByCreationDateDesc(exerciseId, chatMode, participant.getUserId(), Pageable.unpaged());
            if (sessions.isEmpty()) {
                continue;
            }
            for (var session : irisChatSessionRepository.findSessionsWithMessagesByIdIn(sessions.stream().map(IrisChatSession::getId).toList())) {
                var messages = session.getMessages().stream().filter(Objects::nonNull)
                        .filter(message -> message.getSentAt() != null && !message.getSentAt().toInstant().isBefore(participant.getAssignedAt()))
                        .map(message -> new IrisMessageExportDTO(message.getId(), message.getSentAt(), message.getSender() != null ? message.getSender().name() : null,
                                String.join("\n", message.getContent().stream().map(IrisMessageContent::getContentAsString).filter(Objects::nonNull).toList()),
                                message.getHelpful()))
                        .toList();
                if (!messages.isEmpty()) {
                    chats.add(new IrisSolutionStudyChatExportDTO(number, participant.getGroup(), session.getId(), messages));
                }
            }
        }
        return zip(groups.toString(), jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(chats));
    }

    /**
     * Ends the study of an exercise and removes its data; the exercise is an ordinary exercise afterwards.
     *
     * @param exerciseId the study exercise
     */
    public void end(long exerciseId) {
        studyExerciseRepository.deleteByExerciseId(exerciseId);
    }

    private static byte[] zip(String groups, String chats) {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            addEntry(zip, "groups.csv", groups);
            addEntry(zip, "chats.json", chats);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static void addEntry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
