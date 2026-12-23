package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPush;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.Dispatch;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;

/** Instructor view of a page of changes to the tests repository. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TestRepositoryPushPageDTO(List<EntryDTO> entries, @Nullable Long nextBeforeId) {

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record EntryDTO(long id, ZonedDateTime acceptedAt, TestRepositoryPush.Origin origin, String branch, String previousSha, String newSha, String actorLogin,
            List<BuildDTO> builds) {

        public EntryDTO(long id, ZonedDateTime acceptedAt, TestRepositoryPush.Origin origin, String branch, String previousSha, String newSha, String actorLogin) {
            this(id, acceptedAt, origin, branch, previousSha, newSha, actorLogin, new ArrayList<>());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record BuildDTO(long id, long pushId, RepositoryType target, ZonedDateTime requestedAt, @Nullable Dispatch dispatch, @Nullable BuildStatus status, Integer retryCount,
            String requestedTestsCommitHash, String checkedOutTestsCommitHash, Boolean resultSuccessful, boolean attributionConflict) {

        public BuildDTO {
            if (attributionConflict) {
                checkedOutTestsCommitHash = null;
                resultSuccessful = null;
            }
        }
    }
}
