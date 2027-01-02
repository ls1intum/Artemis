package de.tum.cit.aet.artemis.communication.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.communication.repository.ConversationParticipantRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ConversationRepository;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;

@Lazy
@Service
@Profile(PROFILE_CORE)
public class ConversationDataCleanupService {

    private final ConversationRepository conversationRepository;

    private final ConversationParticipantRepository conversationParticipantRepository;

    private final Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService;

    public ConversationDataCleanupService(ConversationRepository conversationRepository, ConversationParticipantRepository conversationParticipantRepository,
            Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService) {
        this.conversationRepository = conversationRepository;
        this.conversationParticipantRepository = conversationParticipantRepository;
        this.searchableEntityWeaviateService = searchableEntityWeaviateService;
    }

    /**
     * Deletes all conversation data (reactions, answer posts, posts, and per-user participant/membership rows) for a
     * course while preserving the conversation/channel structure. The database deletes the answers and reactions together
     * with the posts. The participant rows (channel membership and read state) are removed so no student communication data
     * remains; the (empty) channels themselves are kept for reuse.
     *
     * @param courseId the ID of the course whose conversation data should be deleted
     */
    public void deleteAllConversationDataForCourse(long courseId) {
        conversationRepository.deletePostsByCourseId(courseId);
        conversationParticipantRepository.deleteAllByConversationCourseId(courseId);
        searchableEntityWeaviateService.ifPresent(service -> service.deleteAllPostsForCourseAsync(courseId));
    }
}
