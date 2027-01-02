package de.tum.cit.aet.artemis.communication.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE_AND_SCHEDULING;

import java.time.ZonedDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.communication.repository.SavedPostRepository;

@Lazy
@Service
@Profile(PROFILE_CORE_AND_SCHEDULING)
public class SavedPostScheduleService {

    private static final int DAYS_UNTIL_ARCHIVED_ARE_DELETED = 100;

    private static final Logger log = LoggerFactory.getLogger(SavedPostScheduleService.class);

    private final SavedPostRepository savedPostRepository;

    public SavedPostScheduleService(SavedPostRepository savedPostRepository) {
        this.savedPostRepository = savedPostRepository;
    }

    /**
     * Cleans up all archived/completed posts that are older than specified cutoff date
     */
    @Scheduled(cron = "0 0 0 * * *")
    public void cleanupArchivedSavedPosts() {
        ZonedDateTime cutoffDate = ZonedDateTime.now().minusDays(DAYS_UNTIL_ARCHIVED_ARE_DELETED);

        int deletedPosts = savedPostRepository.deleteAllByCompletedAtBefore(cutoffDate);
        if (deletedPosts > 0) {
            log.info("Deleted {} archived saved posts", deletedPosts);
        }
    }

    /**
     * Cleans up all saved posts where the post entity does not exist anymore
     */
    @Scheduled(cron = "0 5 0 * * *")
    public void cleanupOrphanedSavedPosts() {
        int deletedPosts = savedPostRepository.deleteAllWithoutPost();
        if (deletedPosts > 0) {
            log.info("Deleted {} orphaned post references", deletedPosts);
        }
    }

    /**
     * Cleans up all saved posts where the answer post entity does not exist anymore
     */
    @Scheduled(cron = "0 0 0 * * *")
    public void cleanupOrphanedSavedAnswerPosts() {
        int deletedPosts = savedPostRepository.deleteAllWithoutAnswerPost();
        if (deletedPosts > 0) {
            log.info("Deleted {} orphaned answer post references", deletedPosts);
        }
    }
}
