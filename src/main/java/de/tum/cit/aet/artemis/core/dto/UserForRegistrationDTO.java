package de.tum.cit.aet.artemis.core.dto;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.springframework.data.domain.Page;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.dto.UserContactDTO;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;

/**
 * Generic DTO for displaying a user in a registration modal (search + register flow).
 * Used wherever an instructor needs to search Artemis users and register them into some entity (exam, tutorial group, etc.).
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UserForRegistrationDTO(Long id, String login, String name, String email, String registrationNumber, String profilePictureUrl, boolean isRegistered) {

    public UserForRegistrationDTO(Long id, String login, String firstName, String lastName, String email, String registrationNumber, String imageUrl, boolean registered) {
        this(id, login, User.displayName(firstName, lastName, login), email, registrationNumber, ServedFileUrl.profilePicture(id, imageUrl), registered);
    }

    /**
     * Maps a page of users to registration DTOs, marking each user whose id {@code findRegisteredIds} returns as registered.
     *
     * @param users             the page of users found by the search
     * @param findRegisteredIds returns which of the given user ids are already registered; only called for a non-empty page
     * @return the mapped page with the same page index, size and total as {@code users}
     */
    public static Page<UserForRegistrationDTO> pageOf(Page<UserContactDTO> users, Function<List<Long>, Set<Long>> findRegisteredIds) {
        List<Long> userIds = users.getContent().stream().map(UserContactDTO::id).toList();
        Set<Long> registeredIds = userIds.isEmpty() ? Set.of() : findRegisteredIds.apply(userIds);
        return users.map(user -> new UserForRegistrationDTO(user.id(), user.login(), user.name(), user.email(), user.registrationNumber(), user.profilePictureUrl(),
                registeredIds.contains(user.id())));
    }
}
