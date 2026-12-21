package de.tum.cit.aet.artemis.iris.service.solutionstudy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.dto.UserNameRefDTO;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.message.IrisContextSwitchMarker;
import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;
import de.tum.cit.aet.artemis.iris.domain.message.IrisTextMessageContent;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionStudyParticipant;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContentTypeDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionRequestDTO;
import de.tum.cit.aet.artemis.iris.dto.export.IrisMessageExportDTO;
import de.tum.cit.aet.artemis.iris.dto.export.IrisSolutionStudyChatExportDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSolutionStudyParticipantRepository;
import de.tum.cit.aet.artemis.iris.service.websocket.IrisChatWebsocketService;
import de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus;

/**
 * The Iris solution study of an exercise: which exercises take part, the group of each student a tutor started, and the export and removal of its data when
 * the instructor ends it. A student without a group gets the usual Iris, also in a study exercise.
 */
@Lazy
@Service
@Conditional(IrisEnabled.class)
public class IrisSolutionStudyService {

    private final IrisSolutionStudyParticipantRepository participantRepository;

    private final IrisChatSessionRepository irisChatSessionRepository;

    private final IrisSessionRepository sessions;

    private final IrisChatWebsocketService websocket;

    private final JsonMapper jsonMapper;

    public IrisSolutionStudyService(IrisSolutionStudyParticipantRepository participantRepository, IrisChatSessionRepository irisChatSessionRepository,
            IrisSessionRepository sessions, IrisChatWebsocketService websocket, JsonMapper jsonMapper) {
        this.sessions = sessions;
        this.websocket = websocket;
        this.participantRepository = participantRepository;
        this.irisChatSessionRepository = irisChatSessionRepository;
        this.jsonMapper = jsonMapper;
    }

    public List<UserNameRefDTO> findStudentsAwaitingStart(long courseId, long exerciseId) {
        return participantRepository.findStudentsAwaitingStart(courseId, exerciseId);
    }

    /**
     * Assigns a student a tutor started the study exercise for to a group, once: a later start keeps the group. The group follows from a hash of the
     * student's login and the start time, so the groups need not be equally large.
     *
     * @param exerciseId the study exercise
     * @param userId     the student
     * @param login      the student's login
     */
    public void assignGroup(long exerciseId, long userId, String login, Instant assignedAt) {
        if (participantRepository.existsByExerciseIdAndUserId(exerciseId, userId)) {
            return;
        }
        var group = Math.floorMod(Objects.hash(login, assignedAt), 2) == 0 ? IrisSolutionGroup.OFFER : IrisSolutionGroup.CONTROL;
        try {
            participantRepository.save(new IrisSolutionStudyParticipant(exerciseId, userId, group, assignedAt));
        }
        catch (DataIntegrityViolationException e) {
            // Only a concurrent assignment of this student makes the failed insert a successful start.
            if (!participantRepository.existsByExerciseIdAndUserId(exerciseId, userId)) {
                throw e;
            }
        }
    }

    /**
     * The group of a chat's student, which decides whether the chat has the solution workflow and whether it offers solutions.
     *
     * @param session the chat
     * @return the group when the chat is about a study exercise a tutor started for its student, otherwise null and Iris tutors as usual
     */
    public @Nullable IrisSolutionGroup groupOf(IrisChatSession session) {
        boolean exerciseChat = session.getMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT;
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
     * @param courseId   the course containing the study exercise
     * @param until      inclusive end of the chat export
     * @return a ZIP file with {@code groups.csv}, {@code chats.json} and {@code classifications.csv}
     */
    public byte[] export(long courseId, long exerciseId, Instant until) {
        var participants = participantRepository.findAllByExerciseIdOrderByIdAsc(exerciseId);
        var groups = new StringBuilder("participant,group,assigned_at\n");
        var classifications = new StringBuilder("participant,session_id,answer_id,status\n");
        var chats = new ArrayList<IrisSolutionStudyChatExportDTO>();
        var studySessions = new ArrayList<IrisChatSession>();
        var now = ZonedDateTime.now(ZoneOffset.UTC);
        for (int i = 0; i < participants.size(); i++) {
            var participant = participants.get(i);
            int number = i + 1;
            groups.append(number).append(',').append(participant.getGroup()).append(',').append(participant.getAssignedAt()).append('\n');
            var histories = irisChatSessionRepository.findForStudyExport(courseId, participant.getUserId(), participant.getAssignedAt().atZone(ZoneOffset.UTC), now);
            for (var session : histories) {
                if (session.getMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT && session.getEntityId() == exerciseId) {
                    studySessions.add(session);
                }
                var messages = new ArrayList<IrisMessageExportDTO>();
                for (var message : studyMessages(session, exerciseId, participant.getAssignedAt(), until)) {
                    var text = message.getContent().stream().filter(IrisTextMessageContent.class::isInstance).map(content -> content.getContentAsString()).filter(Objects::nonNull)
                            .collect(Collectors.joining("\n"));
                    if (!text.isBlank()) {
                        messages.add(new IrisMessageExportDTO(message.getId(), message.getSentAt(), message.getSender().name(), text, message.getHelpful()));
                    }
                    if (message.getSender() == IrisMessageSender.LLM) {
                        var check = IrisMessageContentTypeDTO.readFirst(message, IrisSolutionRequestDTO.TYPE, IrisSolutionRequestDTO.class)
                                .filter(marker -> marker.chatMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT && marker.entityId() == exerciseId);
                        if (check.isPresent()) {
                            classifications.append(number).append(',').append(session.getId()).append(',').append(message.getId()).append(',').append(check.get().status())
                                    .append('\n');
                        }
                    }
                }
                if (!messages.isEmpty()) {
                    chats.add(new IrisSolutionStudyChatExportDTO(number, participant.getGroup(), session.getId(), messages));
                }
            }
        }
        var archive = zip(groups.toString(), classifications.toString(), jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(chats));
        participantRepository.updateStatus(exerciseId, SolutionStudyStatus.EXPORTED);
        studySessions.forEach(this::closeOpenOffer);
        return archive;
    }

    private void closeOpenOffer(IrisChatSession session) {
        IrisSolutionOfferDTO.latestIn(session.getMessages()).filter(message -> IrisSolutionOfferDTO.in(message).orElseThrow().response() == null).ifPresent(message -> {
            var response = new IrisSolutionOfferResponseDTO(IrisSolutionResponseVia.STUDY_END, IrisSolutionOutcome.CLOSED, ZonedDateTime.now(), null, null);
            var closed = sessions.claimSolutionOffer(session.getId(), message.getId(), response);
            if (closed != null) {
                websocket.sendMessage(session, closed, null, null);
            }
        });
    }

    private static List<IrisMessage> studyMessages(IrisChatSession session, long exerciseId, Instant start, Instant until) {
        var messages = session.getMessages();
        // Only a session without any switches still has its initial context. Older markers without a source cannot identify the first segment.
        boolean inExercise = messages.stream().filter(Objects::nonNull).filter(message -> message.getSender() == IrisMessageSender.CTXSWAP).findFirst()
                .map(message -> Objects.equals(switchMarker(message).previousExerciseId(), exerciseId))
                .orElse(session.getMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT && session.getEntityId() == exerciseId);
        var result = new ArrayList<IrisMessage>();
        for (var message : messages) {
            if (message == null) {
                continue;
            }
            if (message.getSender() == IrisMessageSender.CTXSWAP) {
                var marker = switchMarker(message);
                inExercise = marker.entityMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT && Objects.equals(marker.entityId(), exerciseId);
                continue;
            }
            if (!inExercise || (message.getSender() != IrisMessageSender.USER && message.getSender() != IrisMessageSender.LLM) || Boolean.TRUE.equals(message.getIntermediate())
                    || message.getSentAt() == null) {
                continue;
            }
            var sentAt = message.getSentAt().toInstant();
            if (!sentAt.isBefore(start) && !sentAt.isAfter(until)) {
                result.add(message);
            }
        }
        return result;
    }

    private static IrisContextSwitchMarker switchMarker(IrisMessage message) {
        return ((IrisJsonMessageContent) message.getContent().getFirst()).readAs(IrisContextSwitchMarker.class);
    }

    /**
     * Ends the study of an exercise and removes its data; the exercise is an ordinary exercise afterwards.
     *
     * @param exerciseId the study exercise
     */
    public void end(long exerciseId) {
        participantRepository.endStudy(exerciseId);
    }

    private static byte[] zip(String groups, String classifications, String chats) {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            addEntry(zip, "groups.csv", groups);
            addEntry(zip, "chats.json", chats);
            addEntry(zip, "classifications.csv", classifications);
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
