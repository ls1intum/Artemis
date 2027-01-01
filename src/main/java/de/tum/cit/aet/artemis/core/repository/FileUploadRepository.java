package de.tum.cit.aet.artemis.core.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.domain.FileUpload;
import de.tum.cit.aet.artemis.core.domain.FileUploadEntityType;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface FileUploadRepository extends ArtemisJpaRepository<FileUpload, Long> {

    /**
     * An uploaded file and the entity it belongs to.
     *
     * @param id         the id of the upload
     * @param path       the stored URI of the file
     * @param filename   the original name of the file
     * @param entityId   the id of the entity the file belongs to, or {@code null} if there is none yet
     * @param entityType the type of that entity, or {@code null} if there is none yet
     */
    record FileUploadRow(Long id, String path, String filename, @Nullable Long entityId, @Nullable FileUploadEntityType entityType) {
    }

    @Query("""
            SELECT f.id, f.path, f.filename, f.entityId, f.entityType
            FROM FileUpload f
            WHERE f.path IN :paths AND (f.entityId = :conversationId OR f.entityId IS NULL)
            ORDER BY CASE WHEN f.entityId IS NOT NULL AND f.entityType IS NOT NULL THEN 0 ELSE 1 END, f.id DESC
            LIMIT 1
            """)
    Optional<FileUploadRow> findConversationUpload(@Param("conversationId") long conversationId, @Param("paths") List<String> paths);

    /***
     * The value "f.entityType = 0" represents a conversation, given by the enum {{@link FileUploadEntityType}}
     *
     * @return List of file uploads that do not have a conversation entity connected to them
     */
    @Query("""
            SELECT f.id, f.path, f.filename, f.entityId, f.entityType
            FROM FileUpload f
                LEFT JOIN Conversation c ON f.entityId = c.id
            WHERE f.entityType = 0
                AND f.entityId IS NOT NULL
                AND c.id IS NULL
            """)
    List<FileUploadRow> findOrphanedConversationReferences();

    /***
     * Finds all file uploads that are not connected to an entity and were created before a given date
     *
     * @param cutoffDate is the date that defines from when the file uploads should be returned. E.g. to give some time before deleting.
     *
     * @return List of file uploads that do not have an entity and were created before a given date
     */
    @Query("""
            SELECT f.id, f.path, f.filename, f.entityId, f.entityType
            FROM FileUpload f
            WHERE (f.entityType IS NULL OR f.entityId IS NULL)
                AND f.creationDate < :cutoffDate
            """)
    List<FileUploadRow> findNullEntityReferences(@Param("cutoffDate") ZonedDateTime cutoffDate);
}
