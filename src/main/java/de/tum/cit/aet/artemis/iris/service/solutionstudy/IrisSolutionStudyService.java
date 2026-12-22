package de.tum.cit.aet.artemis.iris.service.solutionstudy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.dto.UserNameRefDTO;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.message.IrisContextSwitchMarker;
import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOffer;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionRequestStatus;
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
import de.tum.cit.aet.artemis.iris.dto.export.IrisSolutionStudyChatExportDTO;
import de.tum.cit.aet.artemis.iris.dto.export.IrisSolutionStudyChatExportDTO.StudyMessageDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.repository.IrisSolutionStudyParticipantRepository;
import de.tum.cit.aet.artemis.iris.service.websocket.IrisChatWebsocketService;

/** Manages the assignment and export of participants in a single programming exercise. */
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
     * Assigns the student to a group. Reuse the group on retry. The hash of login and start time does not guarantee equally sized groups.
     *
     * @param exerciseId the study exercise
     * @param userId     the student
     * @param login      the student's login
     * @param assignedAt when the tutor started the exercise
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
     * Before the tutor starts the exercise, Iris tutors as usual.
     *
     * @param session the chat session
     * @return the student's group for a running study exercise of a programming exercise chat, otherwise {@code null}
     */
    public @Nullable IrisSolutionGroup groupOf(IrisChatSession session) {
        boolean exerciseChat = session.getMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT;
        return exerciseChat ? groupOf(session.getEntityId(), session.getUserId()) : null;
    }

    public @Nullable IrisSolutionGroup groupOf(long exerciseId, long userId) {
        return participantRepository.findGroup(exerciseId, userId).orElse(null);
    }

    /**
     * Exports the groups and the chats about the exercise from each student's start through the cutoff; it changes nothing and can be repeated.
     *
     * @param courseId   the course of the exercise
     * @param exerciseId the study exercise
     * @param until      the last moment whose messages are included
     * @return the ZIP file with {@code groups.csv} and {@code chats.json}
     */
    public byte[] export(long courseId, long exerciseId, Instant until) {
        var groups = new StringBuilder("login,name,group,assigned_at\n");
        var chats = new ArrayList<IrisSolutionStudyChatExportDTO>();
        var now = ZonedDateTime.now(ZoneOffset.UTC);
        for (var participant : participantRepository.findAllForExport(exerciseId)) {
            var name = Objects.requireNonNullElse(User.displayName(participant.firstName(), participant.lastName(), null), "");
            groups.append(participant.login()).append(',').append(csvText(name)).append(',').append(participant.group()).append(',').append(participant.assignedAt()).append('\n');
            for (var session : irisChatSessionRepository.findForStudyExport(courseId, participant.userId(), participant.assignedAt().atZone(ZoneOffset.UTC), now)) {
                var messages = exportMessages(studyMessages(session, exerciseId, participant.assignedAt(), until), session.getMessages(), exerciseId, until);
                if (!messages.isEmpty()) {
                    chats.add(new IrisSolutionStudyChatExportDTO(participant.login(), participant.group(), session.getId(), messages));
                }
            }
        }
        return zip(groups.toString(), jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(chats));
    }

    /** A spreadsheet runs text that begins like a formula, so a leading quote keeps it as text. */
    private static String csvText(String value) {
        var text = !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
        return '"' + text.replace("\"", "\"\"") + '"';
    }

    /**
     * Ends the study: Iris tutors as usual and every student can start the exercise; the groups stay for the export until they are deleted.
     *
     * @param courseId   the course of the exercise
     * @param exerciseId the study exercise
     */
    public void end(long courseId, long exerciseId) {
        if (participantRepository.markEnded(exerciseId) == 0) {
            // A concurrent or repeated end found the study ended already.
            return;
        }
        var now = ZonedDateTime.now(ZoneOffset.UTC);
        for (var participant : participantRepository.findAllForExport(exerciseId)) {
            for (var session : irisChatSessionRepository.findForStudyExport(courseId, participant.userId(), participant.assignedAt().atZone(ZoneOffset.UTC), now)) {
                if (session.getMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT && session.getEntityId() == exerciseId) {
                    IrisSolutionOffer.latestIn(session.getMessages()).filter(entry -> entry.offer().response() == null)
                            .ifPresent(entry -> closeOffer(session, entry.message().getId(), IrisSolutionResponseVia.STUDY_END));
                }
            }
        }
    }

    public boolean hasData(long exerciseId) {
        return participantRepository.existsByExerciseId(exerciseId);
    }

    public void deleteData(long exerciseId) {
        participantRepository.deleteAssignments(exerciseId);
    }

    /**
     * Closes an open offer. A delayed close must never close a newer offer. The repository checks the message ID under the session lock.
     *
     * @param session   the chat session of the offer
     * @param messageId the offer message
     * @param via       why the offer closes
     */
    public void closeOffer(IrisChatSession session, long messageId, IrisSolutionResponseVia via) {
        var response = new IrisSolutionOfferResponseDTO(via, IrisSolutionOutcome.CLOSED, ZonedDateTime.now(), null, null);
        var closed = sessions.claimSolutionOffer(session.getId(), messageId, response);
        if (closed != null) {
            websocket.sendMessage(session, closed, null, null);
        }
    }

    private static List<StudyMessageDTO> exportMessages(List<IrisMessage> messages, List<IrisMessage> sessionMessages, long exerciseId, Instant until) {
        var ids = messages.stream().map(IrisMessage::getId).collect(Collectors.toSet());
        var classifications = new HashMap<Long, IrisSolutionRequestStatus>();
        // An answer that arrives after a context switch is not exported, but its marker still names the exercise and the question it classified.
        for (var message : sessionMessages) {
            if (message != null && message.getSender() == IrisMessageSender.LLM && message.getSentAt() != null && !message.getSentAt().toInstant().isAfter(until)) {
                IrisMessageContentTypeDTO.find(message, IrisSolutionRequestDTO.TYPE).map(content -> content.readAs(IrisSolutionRequestDTO.class))
                        .filter(marker -> marker.chatMode() == IrisChatMode.PROGRAMMING_EXERCISE_CHAT && marker.entityId() == exerciseId)
                        .ifPresent(marker -> classifications.put(marker.userMessageId(), marker.status()));
            }
        }
        var deliveries = new HashSet<Long>();
        var offers = new HashMap<Long, IrisSolutionOfferDTO>();
        for (var message : messages) {
            if (message.getSender() != IrisMessageSender.LLM) {
                continue;
            }
            var offer = IrisSolutionOffer.read(message).filter(candidate -> candidate.isFor(IrisChatMode.PROGRAMMING_EXERCISE_CHAT, exerciseId)).orElse(null);
            if (offer == null) {
                continue;
            }
            var response = offer.response();
            if (response != null) {
                if (response.answeredAt().toInstant().isAfter(until) || response.replyMessageId() != null && !ids.contains(response.replyMessageId())) {
                    offer = offer.withResponse(null);
                }
                else if (response.answerMessageId() != null && !ids.contains(response.answerMessageId())) {
                    // The click or typed reply was in the window, but the model answered later.
                    offer = offer.withResponse(new IrisSolutionOfferResponseDTO(response.via(), response.via() == IrisSolutionResponseVia.TEXT ? null : response.outcome(),
                            response.answeredAt(), response.replyMessageId(), null));
                }
                else if (response.outcome() == IrisSolutionOutcome.SHOW_SOLUTION && response.answerMessageId() != null) {
                    deliveries.add(response.answerMessageId());
                }
            }
            offers.put(message.getId(), offer);
        }
        var result = new ArrayList<StudyMessageDTO>();
        for (var message : messages) {
            var text = message.getContent().stream().filter(IrisTextMessageContent.class::isInstance).map(content -> content.getContentAsString()).filter(Objects::nonNull)
                    .collect(Collectors.joining("\n"));
            var offer = offers.get(message.getId());
            if (!text.isBlank() || offer != null) {
                boolean fromStudent = message.getSender() == IrisMessageSender.USER;
                result.add(new StudyMessageDTO(message.getId(), message.getSentAt(), message.getSender(), text, message.getHelpful(),
                        fromStudent ? classifications.getOrDefault(message.getId(), IrisSolutionRequestStatus.NOT_CHECKED) : null,
                        fromStudent ? null : deliveries.contains(message.getId()), offer == null ? List.of() : offer.choices(), offer == null ? null : offer.response(),
                        offer == null ? null : offer.reflectedSolutionMessageId()));
            }
        }
        return result;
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
