package de.tum.cit.aet.artemis.communication.dto;

import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.communication.domain.Posting;
import de.tum.cit.aet.artemis.communication.domain.UserRole;

/**
 * What a response shows about postings in addition to their stored values.
 *
 * @param authorRoles    the roles of the authors in the course by user id, without an entry for an author whose role was not determined
 * @param savedPostIds   the posts that the viewer has bookmarked
 * @param savedAnswerIds the answers that the viewer has bookmarked
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PostingDetailsDTO(Map<Long, UserRole> authorRoles, Set<Long> savedPostIds, Set<Long> savedAnswerIds) {

    /**
     * @param authorRoles the roles of the authors in the course by user id
     * @return the details of postings without any bookmark, for example because the posting was just created
     */
    public static PostingDetailsDTO withoutBookmarks(Map<Long, UserRole> authorRoles) {
        return new PostingDetailsDTO(authorRoles, Set.of(), Set.of());
    }

    /**
     * @param posting a post or an answer
     * @return the role of its author in the course, or null if it was not determined
     */
    public @Nullable UserRole authorRole(Posting posting) {
        return posting.getAuthor() == null ? null : authorRoles.get(posting.getAuthor().getId());
    }
}
