package de.tum.cit.aet.artemis.core.dto.vm;

import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.dto.UserDTO;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * View Model extending the UserDTO, which is meant to be used in the user management UI.
 * <p>
 * The schema name ends with DTO because only DTO schemas are part of the OpenAPI specification.
 */
@Schema(name = "ManagedUserDTO")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class ManagedUserVM extends UserDTO {

    @Size(min = Constants.PASSWORD_MIN_LENGTH, max = Constants.PASSWORD_MAX_LENGTH)
    private String password;

    private boolean revokeCredentials;

    public ManagedUserVM() {
        // Empty constructor needed for Jackson.
    }

    public ManagedUserVM(User user) {
        super(user);
    }

    public ManagedUserVM(User user, String password) {
        this(user);
        setPassword(password);
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public boolean isRevokeCredentials() {
        return revokeCredentials;
    }

    public void setRevokeCredentials(boolean revokeCredentials) {
        this.revokeCredentials = revokeCredentials;
    }

    @Override
    public String toString() {
        return "ManagedUserVM{" + "} " + super.toString();
    }
}
