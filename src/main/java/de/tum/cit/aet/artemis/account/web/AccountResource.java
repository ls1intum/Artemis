package de.tum.cit.aet.artemis.account.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.dto.BasicInformationUpdateResultDTO;
import de.tum.cit.aet.artemis.account.dto.PendingEmailChangeDTO;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.service.AccountCredentialRevocationService;
import de.tum.cit.aet.artemis.account.service.AccountSecurityNotificationService;
import de.tum.cit.aet.artemis.account.service.AccountService;
import de.tum.cit.aet.artemis.account.service.EmailChangeService;
import de.tum.cit.aet.artemis.account.service.user.UserService;
import de.tum.cit.aet.artemis.core.dto.CredentialRevocationChoiceDTO;
import de.tum.cit.aet.artemis.core.dto.PasswordChangeDTO;
import de.tum.cit.aet.artemis.core.dto.UserDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EmailAlreadyUsedException;
import de.tum.cit.aet.artemis.core.exception.PasswordViolatesRequirementsException;
import de.tum.cit.aet.artemis.core.security.allowedTools.AllowedTools;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.SessionFreshnessService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.service.file.FileUploadService;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.localvc.service.StudentGitTokenService;
import de.tum.cit.aet.artemis.localvc.service.UserVcsAccessTokenService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing the current user's account.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.ACCOUNT_SETTINGS)
@RestController
@RequestMapping("api/account/")
public class AccountResource {

    public static final String ENTITY_NAME = "user";

    private static final Logger log = LoggerFactory.getLogger(AccountResource.class);

    private final UserRepository userRepository;

    private final UserVcsAccessTokenService userVcsAccessTokenService;

    private final StudentGitTokenService studentGitTokenService;

    private final UserService userService;

    private final AccountService accountService;

    private final FileService fileService;

    private final AccountCredentialRevocationService accountCredentialRevocationService;

    private final AccountSecurityNotificationService accountSecurityNotificationService;

    private final SessionFreshnessService sessionFreshnessService;

    private final EmailChangeService emailChangeService;

    private static final float MAX_PROFILE_PICTURE_FILESIZE_IN_MEGABYTES = 0.1f;

    private final FileUploadService fileUploadService;

    public AccountResource(UserRepository userRepository, UserService userService, AccountService accountService, FileService fileService,
            AccountCredentialRevocationService accountCredentialRevocationService, AccountSecurityNotificationService accountSecurityNotificationService,
            UserVcsAccessTokenService userVcsAccessTokenService, StudentGitTokenService studentGitTokenService, SessionFreshnessService sessionFreshnessService,
            EmailChangeService emailChangeService, FileUploadService fileUploadService) {
        this.userRepository = userRepository;
        this.userVcsAccessTokenService = userVcsAccessTokenService;
        this.studentGitTokenService = studentGitTokenService;
        this.userService = userService;
        this.accountService = accountService;
        this.fileService = fileService;
        this.accountCredentialRevocationService = accountCredentialRevocationService;
        this.accountSecurityNotificationService = accountSecurityNotificationService;
        this.sessionFreshnessService = sessionFreshnessService;
        this.emailChangeService = emailChangeService;
        this.fileUploadService = fileUploadService;
    }

    /**
     * PUT basic-information : update the basic information (name, email, language, image) of the current user's account.
     * <p>
     * A new e-mail address of an internal account is only requested here: it is applied once the owners of both the current and the new address have confirmed it by mail. The
     * other fields are saved immediately.
     *
     * @param userDTO the current user information.
     * @return the ResponseEntity with status 200 (OK) when the user information is updated, with the e-mail change that is waiting for confirmation, if there is one.
     * @throws EmailAlreadyUsedException {@code 400 (Bad Request)} if the email is already used.
     * @throws RuntimeException          {@code 500 (Internal Server Error)} if the user login wasn't found.
     */
    @PutMapping("basic-information")
    @EnforceAtLeastStudent
    @Operation(summary = "Save the basic information of the own account", description = "Replaces the first name, the last name and the language together, so a value that is left out is removed. If Artemis manages the account, a new email address is only requested: a link goes to the new address and, if the account has one, to the current address, and the address changes once every link is confirmed. If such an account has an address, a request without one fails with status 400 and saves nothing. If the account is managed outside Artemis, a new address is saved at once, and a request without one keeps the current address. With SAML2 sign-in only the language is replaced and the email address is ignored. All other values are always ignored.")
    @ApiResponse(responseCode = "200", description = "The values are saved. The body contains the email change that waits for confirmation, if there is one.")
    @ApiResponse(responseCode = "400", description = "A value is invalid, the email address belongs to another account, or the email address cannot be changed now.", content = @Content)
    @ApiResponse(responseCode = "401", description = "The email address cannot be changed until the user signs in again.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The account is managed outside Artemis and registration is switched off.", content = @Content)
    public ResponseEntity<BasicInformationUpdateResultDTO> saveAccount(@Valid @RequestBody UserDTO userDTO) {
        return ResponseEntity.ok(accountService.updateBasicInformationOfCurrentUser(userDTO));
    }

    /**
     * GET pending-email-change : the e-mail change of the current user that is waiting for confirmation.
     *
     * @return the ResponseEntity with status 200 (OK) and the pending change, or 204 (No Content) if none is pending
     */
    @GetMapping("pending-email-change")
    @EnforceAtLeastStudent
    @Operation(summary = "Get the email change of the own account that waits for confirmation")
    @ApiResponse(responseCode = "200", description = "The email change that waits for confirmation.")
    @ApiResponse(responseCode = "204", description = "No email change waits for confirmation.", content = @Content)
    public ResponseEntity<PendingEmailChangeDTO> getPendingEmailChange() {
        return emailChangeService.findPendingChange(userRepository.getUserIdElseThrow()).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * DELETE pending-email-change : withdraws the e-mail change of the current user that is waiting for confirmation.
     *
     * @return the ResponseEntity with status 200 (OK), also if nothing was pending
     */
    @DeleteMapping("pending-email-change")
    @EnforceAtLeastStudent
    @Operation(summary = "Cancel the email change of the own account", description = "Does nothing if no email change waits for confirmation.")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    public ResponseEntity<Void> cancelPendingEmailChange() {
        emailChangeService.cancel(userRepository.getUserIdElseThrow());
        return ResponseEntity.ok().build();
    }

    /**
     * POST pending-email-change/resend : mails new confirmation links for the pending e-mail change to the current and the new address.
     *
     * @return the ResponseEntity with status 200 (OK) and the renewed pending change
     * @throws BadRequestAlertException {@code 400 (Bad Request)} if no change is pending, or the last mails went out a moment ago
     */
    @PostMapping("pending-email-change/resend")
    @EnforceAtLeastStudent
    @Operation(summary = "Send the confirmation links of the email change again", description = "Sends a new link to the new address and, if the account has one, to the current address. The earlier links and confirmations no longer count, and the time to confirm starts again.")
    @ApiResponse(responseCode = "200", description = "The email change with its new dates.")
    @ApiResponse(responseCode = "400", description = "No email change waits for confirmation, or the links cannot be sent now.", content = @Content)
    @ApiResponse(responseCode = "401", description = "The links cannot be sent until the user signs in again.", content = @Content)
    public ResponseEntity<PendingEmailChangeDTO> resendPendingEmailChange() {
        return ResponseEntity.ok(emailChangeService.resend(userRepository.getUser()));
    }

    /**
     * {@code POST /account/change-password} : changes the current user's password.
     *
     * @param passwordChangeDto current and new password.
     * @return the ResponseEntity with status 200 (OK) when the password has been changed.
     * @throws PasswordViolatesRequirementsException {@code 400 (Bad Request)} if the new password does not meet the requirements.
     */
    @FeatureUsage(UserFeature.REGISTRATION_PASSWORD)
    @PostMapping("change-password")
    @EnforceAtLeastStudent
    @Operation(summary = "Change the password of the own account", description = "Ends every other session of the account and cancels an email change that waits for confirmation. Agent tokens created before the change stop working. Passkeys, SSH keys and Git tokens stay unless the request selects them.")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The current password is wrong, or the new password is too short or too long.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The account is managed outside Artemis.", content = @Content)
    public ResponseEntity<Void> changePassword(@RequestBody PasswordChangeDTO passwordChangeDto) {
        User user = userRepository.getUser();
        if (!user.isInternal()) {
            throw new AccessForbiddenException("Only users with internally saved credentials can change their password.");
        }
        if (accountService.isPasswordLengthInvalid(passwordChangeDto.newPassword())) {
            throw new PasswordViolatesRequirementsException();
        }
        userService.changePassword(passwordChangeDto.currentPassword(), passwordChangeDto.newPassword(), passwordChangeDto.revokeCredentialsOrNone());

        return ResponseEntity.ok().build();
    }

    /**
     * {@code POST /account/revoke-credentials} : revokes the selected credentials of the current user, without changing their password.
     * <p>
     * Deliberately available to external users as well. They cannot change their password here at all -- it lives in their identity provider -- so tying revocation to a
     * password change left them with no way to withdraw a passkey, SSH key or access token in one step; they had to delete each one individually across three settings
     * pages. The credentials being revoked are stored by Artemis either way, so who owns the password does not change what can be revoked.
     * <p>
     * Guarded like the per-credential delete endpoints it replaces in bulk ({@code DELETE passkey/{id}}, {@code DELETE user-vcs-access-token},
     * {@code DELETE public-keys/{id}}), which require a session and nothing more. This endpoint therefore grants nobody a capability they did not already have; it only
     * saves the owner from doing it one credential at a time.
     *
     * @param choice which credential types to revoke
     * @return the ResponseEntity with status 200 (OK) when the selected credentials have been revoked
     * @throws BadRequestAlertException {@code 400 (Bad Request)} if the request selects no credential type
     */
    @PostMapping("revoke-credentials")
    @EnforceAtLeastStudent
    @Operation(summary = "Revoke credentials of the own account", description = "Deletes every credential of the selected kinds. The password stays. Accounts that are managed outside Artemis can use it too.")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The request selects no kind of credential.", content = @Content)
    public ResponseEntity<Void> revokeCredentials(@RequestBody CredentialRevocationChoiceDTO choice) {
        if (!choice.revokesAnything()) {
            throw new BadRequestAlertException("At least one credential type must be selected for revocation", ENTITY_NAME, "noCredentialTypeSelected");
        }
        User user = userRepository.getUser();
        log.info("REST request to revoke the credentials of user {}: passkeys={}, sshKeys={}, gitTokens={}", user.getLogin(), choice.passkeys(), choice.sshKeys(),
                choice.gitTokens());
        accountCredentialRevocationService.revokeSelectedCredentials(user, choice, "revoked by the user");
        accountSecurityNotificationService.credentialsRevoked(user, choice);
        return ResponseEntity.ok().build();
    }

    /**
     * DELETE user-vcs-access-token : deletes the personal vcsAccessToken of a user, for a token that leaked or is not needed any more. The personal token is deprecated and
     * cannot be created any more; student and staff git tokens replace it.
     *
     * @return the ResponseEntity with status 200 (OK), with status 404 (Not Found), or with status 400 (Bad Request)
     */
    @FeatureUsage(UserFeature.GIT_CREDENTIALS)
    @DeleteMapping("user-vcs-access-token")
    @EnforceAtLeastStudent
    @Operation(summary = "Delete the personal Git token of the own account", description = "Does nothing if the account has no such token. The personal token is deprecated and cannot be created any more.")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    public ResponseEntity<Void> deleteVcsAccessToken() {
        User user = userRepository.getUser();
        log.debug("REST request to remove VCS access token key of user {}", user.getLogin());
        userVcsAccessTokenService.revoke(user.getId());
        log.debug("Successfully deleted VCS access token of user {}", user.getLogin());
        return ResponseEntity.ok().build();
    }

    /**
     * GET student-git-token : Gets the student git token of the current user for a participation.
     *
     * @param participationId the participation for which the student git token should be fetched
     *
     * @return the student git token belonging to the provided participation and user, or status 401 (Unauthorized) if the session was established before the credentials of the
     *         account last changed
     */
    @FeatureUsage(UserFeature.GIT_CREDENTIALS)
    @GetMapping("student-git-token")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    @Operation(summary = "Get the own Git token for a participation")
    @ApiResponse(responseCode = "200", description = "The token as plain text.", content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = "The ID of the participation is missing or is not a number.", content = @Content)
    @ApiResponse(responseCode = "401", description = "The credentials of the account changed after this sign-in, so the user must sign in again.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The participation belongs to somebody else.", content = @Content)
    @ApiResponse(responseCode = "404", description = "There is no such programming participation, or the user has no token for it yet.", content = @Content)
    public ResponseEntity<String> getStudentGitToken(@RequestParam("participationId") Long participationId) {
        // The token is minted when a participation is started, so reading it back is how a session gets a credential that outlives it.
        sessionFreshnessService.requireCurrentSession();
        User user = userRepository.getUser();

        log.debug("REST request to get student git token of user {} for participation {}", user.getLogin(), participationId);
        return ResponseEntity.ok(studentGitTokenService.findTokenByUserAndParticipationIdOrElseThrow(user, participationId));
    }

    /**
     * PUT student-git-token : Creates a student git token for the current user and participation.
     *
     * @param participationId the participation for which the student git token should be created
     *
     * @return the student git token belonging to the provided participation and user, or status 401 (Unauthorized) if the session was established before the credentials of the
     *         account last changed
     */
    @FeatureUsage(UserFeature.GIT_CREDENTIALS)
    @PutMapping("student-git-token")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    @Operation(summary = "Create the own Git token for a participation")
    @ApiResponse(responseCode = "200", description = "The new token as plain text.", content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = "The ID of the participation is missing or is not a number.", content = @Content)
    @ApiResponse(responseCode = "401", description = "The credentials of the account changed after this sign-in, so the user must sign in again.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The participation belongs to somebody else.", content = @Content)
    @ApiResponse(responseCode = "404", description = "There is no such programming participation.", content = @Content)
    @ApiResponse(responseCode = "409", description = "The user already has a token for this participation.", content = @Content)
    public ResponseEntity<String> createStudentGitToken(@RequestParam("participationId") Long participationId) {
        sessionFreshnessService.requireCurrentSession();
        User user = userRepository.getUser();

        log.debug("REST request to create a new student git token for user {} for participation {}", user.getLogin(), participationId);
        return ResponseEntity.ok(studentGitTokenService.createStudentGitTokenForUserAndParticipationIdOrElseThrow(user, participationId).getToken());
    }

    /**
     * PUT profile-picture : upload a profile picture
     *
     * @param file the image file that is being uploaded
     * @return the ResponseEntity with status 200 (OK) and with body of current user
     */
    @PutMapping(value = "profile-picture", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastStudent
    // The file is required, so the body is too; the part alone leaves it optional in the specification.
    @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true)
    @Operation(summary = "Replace the profile picture of the own account")
    @ApiResponse(responseCode = "200", description = "The user with the address of the new picture.")
    @ApiResponse(responseCode = "400", description = "The file is missing, is not a PNG or JPEG image, or is larger than 0.1 MB. The previous picture stays.", content = @Content)
    public ResponseEntity<UserDTO> updateProfilePicture(@RequestPart MultipartFile file) {
        log.debug("REST request to update profile picture for logged-in user");
        String contentType = file.getContentType();

        // The client declares the content type. The upload service checks the image bytes.
        if (contentType == null || (!contentType.equals("image/png") && !contentType.equals("image/jpeg") && !contentType.equals("image/jpg"))) {
            throw new BadRequestAlertException("The file format is not supported, please make sure to upload a .png or .jpg file.", ENTITY_NAME,
                    "profilePictureFileFormatNotSupported", true);
        }
        else if (file.getSize() > Math.floor(MAX_PROFILE_PICTURE_FILESIZE_IN_MEGABYTES * 1024 * 1024)) {
            throw new BadRequestAlertException("The filesize of your image is too big, please upload a smaller one.", ENTITY_NAME, "profilePictureFilesizeTooBig", true);
        }

        User user = userRepository.getUser();
        String filename = fileUploadService.saveProfilePicture(file);

        // Delete the previous picture only once the new one is stored, so a rejected upload keeps it
        if (user.getImageUrl() != null) {
            fileService.schedulePathForDeletion(new FileSystemLocation.ProfilePicture(user.getImageUrl()).path(), 0);
        }

        // The column stores the filename; the URL the client needs is assembled on the way out, see User.getImageUrl().
        userRepository.updateUserImageUrl(user.getId(), filename);
        user.setImageUrl(filename);
        return ResponseEntity.ok(new UserDTO(user));
    }

    /**
     * DELETE profile-picture : remove current users profile picture
     *
     * @return the ResponseEntity with status 200 (OK)
     */
    @DeleteMapping("profile-picture")
    @EnforceAtLeastStudent
    @Operation(summary = "Remove the profile picture of the own account", description = "Does nothing if the account has no picture.")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    public ResponseEntity<Void> removeProfilePicture() {
        log.debug("REST request to remove profile picture for logged-in user");
        User user = userRepository.getUser();
        if (user.getImageUrl() != null) {
            fileService.schedulePathForDeletion(new FileSystemLocation.ProfilePicture(user.getImageUrl()).path(), 0);
            userRepository.updateUserImageUrl(user.getId(), null);
        }
        return ResponseEntity.ok().build();
    }
}
