package de.tum.cit.aet.artemis.admin.service.export;

import static de.tum.cit.aet.artemis.admin.service.export.DataExportExerciseCreationService.CSV_FILE_EXTENSION;
import static de.tum.cit.aet.artemis.admin.service.export.DataExportUtil.createDirectoryIfNotExistent;
import static de.tum.cit.aet.artemis.admin.service.export.DataExportUtil.retrieveCourseDirPath;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.communication.dto.UserPostingExportDTO;
import de.tum.cit.aet.artemis.communication.repository.ConversationParticipantRepository;
import de.tum.cit.aet.artemis.communication.repository.SavedPostRepository;
import de.tum.cit.aet.artemis.communication.repository.UserPostingExportRepository;
import de.tum.cit.aet.artemis.notification.repository.GlobalNotificationSettingRepository;

/**
 * A service to create the communication data export for users.
 * <p>
 * This includes:
 * <ul>
 * <li>Messages (posts) and thread replies (answer posts)</li>
 * <li>Reactions to posts and answer posts</li>
 * <li>Saved/bookmarked posts</li>
 * <li>Notification settings</li>
 * <li>Conversation participations (channels, group chats, direct messages)</li>
 * </ul>
 * Communication data per course is stored in course-specific CSV files,
 * while saved posts, notification settings, and conversation participations are stored in root-level files.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class DataExportCommunicationDataService {

    private final UserPostingExportRepository postingExportRepository;

    private final SavedPostRepository savedPostRepository;

    private final GlobalNotificationSettingRepository globalNotificationSettingRepository;

    private final ConversationParticipantRepository conversationParticipantRepository;

    public DataExportCommunicationDataService(UserPostingExportRepository postingExportRepository, SavedPostRepository savedPostRepository,
            GlobalNotificationSettingRepository globalNotificationSettingRepository, ConversationParticipantRepository conversationParticipantRepository) {
        this.postingExportRepository = postingExportRepository;
        this.savedPostRepository = savedPostRepository;
        this.globalNotificationSettingRepository = globalNotificationSettingRepository;
        this.conversationParticipantRepository = conversationParticipantRepository;
    }

    /**
     * Creates the communication data export for a user containing all posts, answer posts, reactions,
     * saved posts, and notification settings.
     *
     * @param userId           the id of the user
     * @param workingDirectory the working directory
     * @throws IOException if an error occurs while accessing the file system
     */
    public void createCommunicationDataExport(long userId, Path workingDirectory) throws IOException {
        // A course may have only replies or reactions. Create its sections on the first row of any kind.
        var byCourse = new HashMap<String, CourseMessages>();
        for (var post : postingExportRepository.findPostsForExportByAuthorId(userId)) {
            byCourse.computeIfAbsent(post.courseShortName(), key -> new CourseMessages()).posts.add(post);
        }
        for (var reply : postingExportRepository.findRepliesForExportByAuthorId(userId)) {
            byCourse.computeIfAbsent(reply.courseShortName(), key -> new CourseMessages()).replies.add(reply);
        }
        for (var reaction : postingExportRepository.findReactionsForExportByUserId(userId)) {
            byCourse.computeIfAbsent(reaction.courseShortName(), key -> new CourseMessages()).reactions.add(reaction);
        }
        for (var entry : byCourse.entrySet()) {
            var courseDir = retrieveCourseDirPath(workingDirectory, entry.getKey());
            createDirectoryIfNotExistent(courseDir);
            createCommunicationDataCsvFile(courseDir, entry.getValue());
        }

        createSavedPostsExport(userId, workingDirectory);
        createNotificationSettingsExport(userId, workingDirectory);
        createConversationParticipationsExport(userId, workingDirectory);
    }

    private static final class CourseMessages {

        private final List<UserPostingExportDTO> posts = new ArrayList<>();

        private final List<UserPostingExportDTO> replies = new ArrayList<>();

        private final List<UserPostingExportDTO> reactions = new ArrayList<>();
    }

    private void createCommunicationDataCsvFile(Path courseDir, CourseMessages messages) throws IOException {
        String[] headers = { "content/emoji", "creation date", "post content reaction/reply belongs to" };
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder().setHeader(headers).get();
        try (final CSVPrinter printer = new CSVPrinter(Files.newBufferedWriter(courseDir.resolve("messages_posts_reactions" + CSV_FILE_EXTENSION)), csvFormat)) {
            printer.println();
            printer.print("Messages/Posts");
            printer.println();
            printer.println();
            for (var post : messages.posts) {
                printer.printRecord(post.content(), post.creationDate());
            }
            printer.println();
            printer.print("Thread replies");
            printer.println();
            printer.println();
            for (var reply : messages.replies) {
                printer.printRecord(reply.content(), reply.creationDate(), reply.referencedContent());
            }
            printer.println();
            printer.print("Reactions");
            printer.println();
            printer.println();
            for (var reaction : messages.reactions) {
                printer.printRecord(reaction.content(), reaction.creationDate(), reaction.referencedContent());
            }
            printer.flush();
        }
    }

    /**
     * Creates a CSV file containing the user's saved/bookmarked posts.
     *
     * @param userId           the id of the user
     * @param workingDirectory the directory where the export is stored
     * @throws IOException if an error occurs while writing the file
     */
    private void createSavedPostsExport(long userId, Path workingDirectory) throws IOException {
        var savedPosts = savedPostRepository.findAllForExportByUserId(userId);
        if (savedPosts.isEmpty()) {
            return;
        }

        String[] headers = { "post_id", "post_type", "status", "completed_at" };
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder().setHeader(headers).get();

        try (final CSVPrinter printer = new CSVPrinter(Files.newBufferedWriter(workingDirectory.resolve("saved_posts" + CSV_FILE_EXTENSION)), csvFormat)) {
            for (var savedPost : savedPosts) {
                printer.printRecord(savedPost.postId(), savedPost.postType(), savedPost.status(), savedPost.completedAt());
            }
            printer.flush();
        }
    }

    /**
     * Creates a CSV file containing the user's global notification settings.
     *
     * @param userId           the id of the user
     * @param workingDirectory the directory where the export is stored
     * @throws IOException if an error occurs while writing the file
     */
    private void createNotificationSettingsExport(long userId, Path workingDirectory) throws IOException {
        var notificationSettings = globalNotificationSettingRepository.findByUserId(userId);
        if (notificationSettings.isEmpty()) {
            return;
        }

        String[] headers = { "notification_type", "enabled" };
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder().setHeader(headers).get();

        try (final CSVPrinter printer = new CSVPrinter(Files.newBufferedWriter(workingDirectory.resolve("notification_settings" + CSV_FILE_EXTENSION)), csvFormat)) {
            for (var setting : notificationSettings) {
                printer.printRecord(setting.notificationType(), setting.enabled());
            }
            printer.flush();
        }
    }

    /**
     * Creates a CSV file containing the user's conversation participations.
     * This includes channels, group chats, and direct messages (one-to-one chats).
     *
     * @param userId           the id of the user
     * @param workingDirectory the directory where the export is stored
     * @throws IOException if an error occurs while writing the file
     */
    private void createConversationParticipationsExport(long userId, Path workingDirectory) throws IOException {
        var participations = conversationParticipantRepository.findParticipationsForExportByUserId(userId);
        if (participations.isEmpty()) {
            return;
        }

        String[] headers = { "course_title", "conversation_type", "conversation_name", "is_moderator", "is_muted", "is_hidden", "is_favorite", "joined_at" };
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder().setHeader(headers).get();

        try (final CSVPrinter printer = new CSVPrinter(Files.newBufferedWriter(workingDirectory.resolve("conversation_participations" + CSV_FILE_EXTENSION)), csvFormat)) {
            for (var participation : participations) {
                printer.printRecord(participation.courseTitle(), participation.conversationType(), participation.conversationName(), participation.moderator(),
                        participation.muted(), participation.hidden(), participation.favorite(), participation.lastRead());
            }
            printer.flush();
        }
    }
}
