package de.tum.cit.aet.artemis.core.dto.pageablesearch;

import java.util.HashSet;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.Explode;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

// TODO: convert to Record, use composition for common attributes
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class UserPageableSearchDTO extends SearchTermPageableSearchDTO<String> {

    /**
     * Set of authorities users need to match.
     */
    @Parameter(description = "ADMIN and other authorities without the prefix ROLE_, or NO_AUTHORITY, separated by commas", array = @ArraySchema(schema = @Schema(implementation = String.class)), explode = Explode.FALSE)
    private Set<String> authorities = new HashSet<>();

    /**
     * Set of origins users need to match.
     */
    @Parameter(description = "INTERNAL or EXTERNAL, separated by commas", array = @ArraySchema(schema = @Schema(implementation = String.class)), explode = Explode.FALSE)
    private Set<String> origins = new HashSet<>();

    /**
     * Set of status users need to match.
     */
    @Parameter(description = "ACTIVATED or DEACTIVATED, separated by commas", array = @ArraySchema(schema = @Schema(implementation = String.class)), explode = Explode.FALSE)
    private Set<String> status = new HashSet<>();

    private boolean findWithoutCourseEnrollment = false;

    /**
     * Set of registrationNumbers users need to match
     */
    @Parameter(description = "WITH_REG_NO or WITHOUT_REG_NO, separated by commas", array = @ArraySchema(schema = @Schema(implementation = String.class)), explode = Explode.FALSE)
    private Set<String> registrationNumbers = new HashSet<>();

    public Set<String> getAuthorities() {
        return authorities;
    }

    public void setAuthorities(Set<String> authorities) {
        this.authorities = authorities;
    }

    public Set<String> getOrigins() {
        return origins;
    }

    public void setOrigins(Set<String> origins) {
        this.origins = origins;
    }

    public Set<String> getStatus() {
        return status;
    }

    public void setStatus(Set<String> status) {
        this.status = status;
    }

    public Set<String> getRegistrationNumbers() {
        return registrationNumbers;
    }

    public void setRegistrationNumbers(Set<String> registrationNumbers) {
        this.registrationNumbers = registrationNumbers;
    }

    public boolean isFindWithoutCourseEnrollment() {
        return findWithoutCourseEnrollment;
    }

    public void setFindWithoutCourseEnrollment(boolean findWithoutCourseEnrollment) {
        this.findWithoutCourseEnrollment = findWithoutCourseEnrollment;
    }
}
