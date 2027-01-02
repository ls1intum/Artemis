package de.tum.cit.aet.artemis.course.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;

/**
 * A privacy-safe course member response.
 *
 * @param id                        the user identifier
 * @param login                     the optional login
 * @param name                      the optional display name
 * @param firstName                 the optional first name
 * @param lastName                  the optional last name
 * @param email                     the optional email address
 * @param visibleRegistrationNumber the optional registration number approved for this response
 * @param imageUrl                  the optional profile image URL
 * @param activated                 whether the account is activated
 * @param internal                  whether the account is managed internally
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseMemberDTO(long id, @Nullable String login, @Nullable String name, @Nullable String firstName, @Nullable String lastName, @Nullable String email,
        @Nullable String visibleRegistrationNumber, @Nullable String imageUrl, boolean activated, boolean internal) {

    /** Builds the reduced response for the member search: identity and display data only, without e-mail address and registration number. */
    public CourseMemberDTO(long id, String login, @Nullable String firstName, @Nullable String lastName, @Nullable String imageUrl, boolean activated, boolean internal) {
        this(id, login, firstName, lastName, null, null, imageUrl, activated, internal);
    }

    /** Builds a member list entry from the authorized role query, including the registration number. */
    public CourseMemberDTO(long id, String login, @Nullable String firstName, @Nullable String lastName, @Nullable String email, @Nullable String registrationNumber,
            @Nullable String imageUrl, boolean activated, boolean internal) {
        this(id, login, User.displayName(firstName, lastName, login), firstName, lastName, email, registrationNumber, ServedFileUrl.profilePicture(id, imageUrl), activated,
                internal);
    }
}
