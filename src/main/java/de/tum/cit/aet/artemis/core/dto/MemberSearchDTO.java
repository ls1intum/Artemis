package de.tum.cit.aet.artemis.core.dto;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.CourseRole;

/** Public member fields and all roles in the requested course, even when a search filters by a single role. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MemberSearchDTO(long id, String login, @Nullable String firstName, @Nullable String lastName, @Nullable String imageUrl, Set<CourseRole> roles, boolean moderator) {

    /** A participant can have several roles or no current course role. Course-wide channel members may have no participant row. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record MemberRoleRowDTO(long id, String login, @Nullable String firstName, @Nullable String lastName, @Nullable String imageUrl, @Nullable CourseRole role,
            @Nullable Boolean moderator) {
    }

    /**
     * Combines roles without changing the order of the page.
     *
     * @param rows the ordered member and role rows
     * @return one result per user
     */
    public static List<MemberSearchDTO> fromRows(List<MemberRoleRowDTO> rows) {
        Map<Long, MemberSearchDTO> members = new LinkedHashMap<>();
        for (var row : rows) {
            var member = members.computeIfAbsent(row.id(), id -> new MemberSearchDTO(id, row.login(), row.firstName(), row.lastName(), row.imageUrl(),
                    EnumSet.noneOf(CourseRole.class), Boolean.TRUE.equals(row.moderator())));
            if (row.role() != null) {
                member.roles().add(row.role());
            }
        }
        return List.copyOf(members.values());
    }
}
