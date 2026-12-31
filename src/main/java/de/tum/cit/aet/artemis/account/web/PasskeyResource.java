package de.tum.cit.aet.artemis.account.web;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.config.PasskeyEnabled;
import de.tum.cit.aet.artemis.account.domain.PasskeyCredential;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.dto.PasskeyAdminDTO;
import de.tum.cit.aet.artemis.account.dto.PasskeyDTO;
import de.tum.cit.aet.artemis.account.repository.PasskeyCredentialsRepository;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.repository.passkey.ArtemisUserCredentialRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.config.validator.Base64Url;
import de.tum.cit.aet.artemis.core.domain.converter.BytesConverter;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceSuperAdmin;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for public endpoints regarding the webauthn (Web Authentication) API, e.g. used for passkeys.
 * Provides endpoints for retrieving and deleting passkeys associated with a user.
 * <p>
 * This controller is only active when the "core" profile is enabled.
 */
@Conditional(PasskeyEnabled.class)
@Lazy
@FeatureUsage(UserFeature.PASSKEYS)
@RestController
@RequestMapping("api/account/passkeys/")
public class PasskeyResource {

    private static final Logger log = LoggerFactory.getLogger(PasskeyResource.class);

    private final Optional<String> artemisInternalAdminUsername;

    private final ArtemisUserCredentialRepository artemisUserCredentialRepository;

    private final UserRepository userRepository;

    private final PasskeyCredentialsRepository passkeyCredentialsRepository;

    /**
     * @param userRepository                  for accessing user data
     * @param artemisUserCredentialRepository for managing user credentials
     */
    public PasskeyResource(ArtemisUserCredentialRepository artemisUserCredentialRepository, UserRepository userRepository,
            PasskeyCredentialsRepository passkeyCredentialsRepository,
            @Value("${artemis.user-management.internal-admin.username:#{null}}") Optional<String> artemisInternalAdminUsername) {
        this.artemisUserCredentialRepository = artemisUserCredentialRepository;
        this.userRepository = userRepository;
        this.passkeyCredentialsRepository = passkeyCredentialsRepository;
        this.artemisInternalAdminUsername = artemisInternalAdminUsername;
    }

    /**
     * GET /passkeys/user : retrieve all passkeys for the current user
     *
     * @return list of {@link PasskeyDTO} that contains the passkeys of the current user
     */
    @GetMapping("user")
    @EnforceAtLeastStudent
    @Operation(summary = "List the passkeys of the own account")
    @ApiResponse(responseCode = "200", description = "The passkeys.")
    public ResponseEntity<List<PasskeyDTO>> getPasskeys() {
        User user = userRepository.getUser();
        log.debug("Retrieving passkeys for user with id: {}", user.getId());

        List<PasskeyDTO> passkeys = artemisUserCredentialRepository.findPasskeyDtosByUserId(BytesConverter.longToBytes(user.getId()));

        return ResponseEntity.ok(passkeys);
    }

    /**
     * GET /passkeys/admin : retrieve all passkeys for admin users for super admin management
     *
     * @return list of {@link PasskeyAdminDTO} that contains all passkeys of admin users with user information
     */
    @GetMapping("admin")
    @EnforceSuperAdmin
    @Operation(summary = "List the passkeys of the accounts with the administrator role")
    @ApiResponse(responseCode = "200", description = "The passkeys with their owners.")
    @ApiResponse(responseCode = "403", description = "The caller is not a super administrator, or the server requires a sign-in with an approved passkey.", content = @Content)
    public ResponseEntity<List<PasskeyAdminDTO>> getAllPasskeysForAdmin() {
        log.debug("Retrieving all passkeys for admin users for super admin management");

        List<PasskeyAdminDTO> passkeys = passkeyCredentialsRepository.findPasskeysForAdminUsers();

        return ResponseEntity.ok(passkeys);
    }

    private <T> ResponseEntity<T> logAndReturnNotFound() {
        log.warn("A requested credential was not found in the repository");
        return ResponseEntity.notFound().build();
    }

    /**
     * PUT /passkeys/:credentialId : update the label of a passkey for the current user
     *
     * @param credentialId            of the passkey to be updated
     * @param passkeyWithUpdatedLabel containing the new label for the passkey
     * @return {@link ResponseEntity} with HTTP status 200 (OK) if the update is successful
     */
    @PutMapping("{passkeyId}")
    @EnforceAtLeastStudent
    @Operation(summary = "Rename a passkey of the own account", description = "Only the label of the body is used, all other values are ignored.")
    @ApiResponse(responseCode = "200", description = "The passkey with its new label.")
    @ApiResponse(responseCode = "400", description = "The ID in the path is not Base64url.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The user has no such passkey.", content = @Content)
    public ResponseEntity<PasskeyDTO> updatePasskeyLabel(@PathVariable("passkeyId") @Base64Url String credentialId, @RequestBody PasskeyDTO passkeyWithUpdatedLabel) {
        User currentUser = userRepository.getUser();
        log.debug("User with id {} is updating the label of a passkey", currentUser.getId());
        Optional<PasskeyCredential> credentialToBeUpdated = passkeyCredentialsRepository.findByCredentialId(credentialId);

        if (credentialToBeUpdated.isEmpty()) {
            return logAndReturnNotFound();
        }

        PasskeyCredential passkeyCredential = credentialToBeUpdated.get();
        boolean isUserAllowedToUpdatePasskey = passkeyCredential.getUser().getId().equals(currentUser.getId());
        if (!isUserAllowedToUpdatePasskey) {
            log.warn("User with id {} tried to update passkey {} owned by user {}", currentUser.getId(), passkeyCredential.getId(), passkeyCredential.getUser().getId());
            return ResponseEntity.notFound().build();
        }

        if (passkeyCredentialsRepository.updateLabel(passkeyCredential.getId(), passkeyWithUpdatedLabel.label(), currentUser.getLogin(), Instant.now()) == 0) {
            return logAndReturnNotFound();
        }
        passkeyCredential.setLabel(passkeyWithUpdatedLabel.label());

        log.debug("Successfully updated label of a passkey of user with id {}", currentUser.getId());
        return ResponseEntity.ok(passkeyCredential.toDto());
    }

    /**
     * DELETE /passkeys/:credentialId : delete passkey with matching id for the current user
     *
     * @param credentialId of the passkey to be deleted
     * @return {@link ResponseEntity} with HTTP status 204 (No Content) if the deletion is successful
     */
    @DeleteMapping("{passkeyId}")
    @EnforceAtLeastStudent
    @Operation(summary = "Delete a passkey of the own account")
    @ApiResponse(responseCode = "204", description = "The passkey is deleted.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The ID in the path is not Base64url.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The user has no such passkey.", content = @Content)
    public ResponseEntity<Void> deletePasskey(@PathVariable("passkeyId") @Base64Url String credentialId) {
        User currentUser = userRepository.getUser();
        log.debug("User with id {} is deleting a passkey", currentUser.getId());
        Optional<Long> ownerId = passkeyCredentialsRepository.findUserIdByCredentialId(credentialId);

        if (ownerId.isEmpty()) {
            return logAndReturnNotFound();
        }

        boolean isUserAllowedToDeletePasskey = ownerId.get().equals(currentUser.getId());
        if (!isUserAllowedToDeletePasskey) {
            log.warn("User with id {} tried to delete a passkey owned by user {}", currentUser.getId(), ownerId.get());
            return ResponseEntity.notFound().build();
        }

        artemisUserCredentialRepository.delete(Bytes.fromBase64(credentialId));
        return ResponseEntity.noContent().build();
    }

    /**
     * PUT /passkeys/:credentialId/approval : update the super admin approval status of a passkey
     *
     * @param credentialId         of the passkey to be updated
     * @param isSuperAdminApproved the new approval status for the passkey
     * @return {@link ResponseEntity} with HTTP status 200 (OK) and the updated passkey if successful
     */
    @PutMapping("{passkeyId}/approval")
    @EnforceSuperAdmin
    @Operation(summary = "Approve a passkey or revoke its approval", description = "The body is true or false.")
    @ApiResponse(responseCode = "200", description = "The passkey with its new approval status.")
    @ApiResponse(responseCode = "400", description = "The ID in the path is not Base64url, or the approval of a passkey of the internal administrator would be revoked.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not a super administrator, or the server requires a sign-in with an approved passkey.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The passkey does not exist.", content = @Content)
    public ResponseEntity<PasskeyDTO> updatePasskeyApproval(@PathVariable("passkeyId") @Base64Url String credentialId, @RequestBody boolean isSuperAdminApproved) {
        log.debug("Updating approval status for passkey with id: {}", credentialId);

        Optional<PasskeyCredential> credentialToBeUpdated = passkeyCredentialsRepository.findByCredentialId(credentialId);

        if (credentialToBeUpdated.isEmpty()) {
            return logAndReturnNotFound();
        }

        PasskeyCredential passkeyCredential = credentialToBeUpdated.get();
        String userLogin = passkeyCredential.getUser().getLogin();

        boolean isTryingToRevokeInternalAdminUserApproval = artemisInternalAdminUsername.isPresent() && artemisInternalAdminUsername.get().equals(userLogin)
                && !isSuperAdminApproved;
        if (isTryingToRevokeInternalAdminUserApproval) {
            throw new BadRequestAlertException("Cannot revoke approval for internal admin's passkey; if you want to revoke the approval delete the passkey instead.",
                    "PasskeyCredential", "passkeyAuth.cannotRevokeInternalAdminPasskeyApproval");
        }

        String modifiedBy = SecurityUtils.getCurrentUserLogin().orElse(Constants.SYSTEM_ACCOUNT);
        if (passkeyCredentialsRepository.updateSuperAdminApproval(passkeyCredential.getId(), isSuperAdminApproved, modifiedBy, Instant.now()) == 0) {
            return logAndReturnNotFound();
        }
        passkeyCredential.setSuperAdminApproved(isSuperAdminApproved);

        log.debug("Successfully updated approval status for passkey with id: {}", credentialId);
        return ResponseEntity.ok(passkeyCredential.toDto());
    }
}
