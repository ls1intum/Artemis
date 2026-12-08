package de.tum.cit.aet.artemis.localvc.service.sshuserkeys;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.apache.sshd.common.config.keys.AuthorizedKeyEntry;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.localvc.service.ssh.HashUtils;
import de.tum.cit.aet.artemis.programming.domain.UserSshPublicKey;
import de.tum.cit.aet.artemis.programming.dto.UserSshPublicKeyDTO;
import de.tum.cit.aet.artemis.programming.repository.UserSshPublicKeyRepository;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class UserSshPublicKeyService {

    /**
     * The maximum number of SSH public keys a user can have registered at the same time.
     */
    public static final int MAX_KEYS_PER_USER = 50;

    /**
     * Any kind of line break, also the ones that are not a line feed or a carriage return.
     */
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");

    private final UserSshPublicKeyRepository userSshPublicKeyRepository;

    public UserSshPublicKeyService(UserSshPublicKeyRepository userSshPublicKeyRepository) {
        this.userSshPublicKeyRepository = userSshPublicKeyRepository;
    }

    /**
     * Registers an SSH public key for a user. The value must be one line that fits into the database column and holds a key that the SSH library can read. Blank
     * space and line breaks around the line are removed before it is stored. Only the key types and sizes that {@link SshPublicKeyTypes} accepts can be added, and
     * no certificates. Keys must have a unique SHA-512 fingerprint. The error for a duplicate is the same regardless of which user owns it.
     * A user can have at most {@link #MAX_KEYS_PER_USER} keys and an expiry date must not lie in the past.
     *
     * @param user         the {@link User} for whom the SSH key is being created.
     * @param sshPublicKey the key line as in a .pub file, with the label and the expiry date that the user chose
     * @throws BadRequestAlertException if the key cannot be added, with an error key that says why
     */
    public void createSshKeyForUser(User user, UserSshPublicKeyDTO sshPublicKey) {
        // The line as it is stored: without the blank space and the line break that a pasted file has around it.
        String keyLine = sshPublicKey.publicKey() == null ? "" : sshPublicKey.publicKey().strip();
        // Checked before anything reads the line, so that an oversized one costs nothing.
        if (keyLine.length() > UserSshPublicKey.MAX_PUBLIC_KEY_LENGTH) {
            throw new BadRequestAlertException("The key is longer than " + UserSshPublicKey.MAX_PUBLIC_KEY_LENGTH + " characters", "SSH key", "keyTooLong", true);
        }
        // One key is one line. The parser treats a line break like a space, so it would read a second line as the comment of the first key: the whole text
        // would be stored, and only its first key would be checked.
        if (keyLine.indexOf('\0') >= 0 || LINE_BREAK.matcher(keyLine).find()) {
            throw invalidKeyFormat();
        }
        AuthorizedKeyEntry keyEntry = parseKeyLine(keyLine);
        PublicKey publicKey = resolvePublicKey(keyEntry);
        switch (SshPublicKeyTypes.classify(publicKey)) {
            case CERTIFICATE_NOT_ACCEPTED ->
                throw new BadRequestAlertException("Certificates are not accepted, add the public key itself", "SSH key", "certificateNotAccepted", true);
            case RSA_KEY_TOO_SHORT ->
                throw new BadRequestAlertException("RSA keys need at least " + SshPublicKeyTypes.MINIMUM_RSA_KEY_BITS + " bits", "SSH key", "rsaKeyTooShort", true);
            case KEY_TYPE_NOT_ACCEPTED -> throw keyTypeNotAccepted();
            case ACCEPTED -> {
                // continue with the checks below
            }
        }
        String keyHash = HashUtils.getSha512Fingerprint(publicKey);

        if (sshPublicKey.expiryDate() != null && sshPublicKey.expiryDate().isBefore(ZonedDateTime.now())) {
            throw new BadRequestAlertException("The expiry date of the key must not lie in the past", "SSH key", "keyExpiryDateInPast", true);
        }
        if (userSshPublicKeyRepository.findByKeyHash(keyHash).isPresent()) {
            throw new BadRequestAlertException("The key cannot be added", "SSH key", "keyNotAccepted", true);
        }

        UserSshPublicKey newUserSshPublicKey = new UserSshPublicKey();
        newUserSshPublicKey.setUserId(user.getId());
        newUserSshPublicKey.setPublicKey(keyLine);
        newUserSshPublicKey.setKeyHash(keyHash);
        setLabelForKey(newUserSshPublicKey, sshPublicKey.label(), keyEntry.getComment());
        newUserSshPublicKey.setCreationDate(ZonedDateTime.now());

        if (sshPublicKey.expiryDate() != null) {
            var expiryDate = sshPublicKey.expiryDate().withHour(3).withMinute(0).withSecond(0).withNano(0).plusDays(1);
            newUserSshPublicKey.setExpiryDate(expiryDate);
        }

        userSshPublicKeyRepository.saveWithUserLimit(newUserSshPublicKey, MAX_KEYS_PER_USER);
    }

    /**
     * Reads a key line. The line can start with options as in an authorized_keys file, which the parser separates from the key.
     *
     * @param keyLine the line that the user sent
     * @return the parsed entry, with the key type, the key data and the comment
     * @throws BadRequestAlertException if the line is empty, a comment line, or not a key type followed by Base64 data
     */
    private static AuthorizedKeyEntry parseKeyLine(String keyLine) {
        AuthorizedKeyEntry keyEntry;
        try {
            keyEntry = AuthorizedKeyEntry.parseAuthorizedKeyEntry(keyLine);
        }
        catch (IllegalArgumentException e) {
            throw invalidKeyFormat();
        }
        // The parser answers with null for an empty line and for a line that starts with a hash sign.
        if (keyEntry == null) {
            throw invalidKeyFormat();
        }
        return keyEntry;
    }

    /**
     * Turns the key data of a parsed line into a public key.
     *
     * @param keyEntry the parsed line
     * @return the public key
     * @throws BadRequestAlertException if the SSH library does not know the key type, or if the data is not a key of that type
     */
    private static PublicKey resolvePublicKey(AuthorizedKeyEntry keyEntry) {
        // A well-formed line of a type that the SSH library has no decoder for, for example a type that a newer OpenSSH version introduced.
        if (KeyUtils.getPublicKeyEntryDecoder(keyEntry.getKeyType()) == null) {
            throw keyTypeNotAccepted();
        }
        try {
            return keyEntry.resolvePublicKey(null, null, null);
        }
        catch (IOException | GeneralSecurityException | RuntimeException e) {
            // The data ends too early, names another type than the line does, or holds numbers that are not a key. The decoders report this in many ways.
            throw invalidKeyFormat();
        }
    }

    private static BadRequestAlertException invalidKeyFormat() {
        return new BadRequestAlertException("Invalid SSH key format", "SSH key", "invalidKeyFormat", true);
    }

    private static BadRequestAlertException keyTypeNotAccepted() {
        return new BadRequestAlertException("Only ECDSA keys on P-384 or P-521 and RSA keys are accepted", "SSH key", "keyTypeNotAccepted", true);
    }

    /**
     * Sets the label for the provided SSH public key. Without a label, the comment of the key is used, and without a comment a numbered default.
     *
     * @param newSshPublicKey the {@link UserSshPublicKey} for which the label is being set.
     * @param label           the label to assign to the SSH key, or null/empty to use the default logic.
     * @param comment         the comment that follows the key in its line, or null if it has none
     * @throws BadRequestAlertException if the key label is longer than 50 characters
     */
    private void setLabelForKey(UserSshPublicKey newSshPublicKey, String label, String comment) {
        if (StringUtils.isBlank(label)) {
            // The comment as the parser reports it, because a line can start with options, so the comment is not always what follows the second word.
            label = StringUtils.isNotBlank(comment) ? comment : "Key " + (userSshPublicKeyRepository.countByUserId(newSshPublicKey.getUserId()) + 1);
        }
        if (label.length() <= 50) {
            newSshPublicKey.setLabel(label);
        }
        else {
            throw new BadRequestAlertException("Key label is too long", "SSH key", "keyLabelTooLong", true);
        }
    }

    /**
     * Retrieves the SSH public key for the specified user by key ID.
     *
     * @param user  the {@link User} to whom the SSH key belongs.
     * @param keyId the ID of the SSH key.
     * @return the {@link UserSshPublicKey} if found and belongs to the user.
     * @throws AccessForbiddenException if the key does not belong to the user, or does not exist
     */
    public UserSshPublicKey getSshKeyForUser(User user, Long keyId) {
        Optional<UserSshPublicKey> userSshPublicKey = userSshPublicKeyRepository.findByIdAndUserId(keyId, user.getId());
        return userSshPublicKey.orElseThrow(() -> new AccessForbiddenException("SSH key", keyId));
    }

    /**
     * Retrieves all SSH public keys associated with the specified user.
     *
     * @param user the {@link User} whose SSH keys are to be retrieved.
     * @return a list of {@link UserSshPublicKey} objects for the user.
     */
    public List<UserSshPublicKeyDTO> getAllSshKeysForUser(User user) {
        return getAllSshKeysForUser(user.getId());
    }

    /**
     * Retrieves all SSH public keys of a user.
     *
     * @param userId the id of the user
     * @return the user's SSH public keys
     */
    public List<UserSshPublicKeyDTO> getAllSshKeysForUser(long userId) {
        return userSshPublicKeyRepository.findAllByUserId(userId).stream().map(UserSshPublicKeyDTO::of).toList();
    }

    /**
     * Deletes the specified SSH public key for the given user ID.
     *
     * @param userId the ID of the user.
     * @param keyId  the ID of the SSH key to delete.
     * @throws AccessForbiddenException if the key does not belong to the user.
     */
    public void deleteUserSshPublicKey(Long userId, Long keyId) {
        if (userSshPublicKeyRepository.existsByIdAndUserId(keyId, userId)) {
            userSshPublicKeyRepository.deleteById(keyId);
        }
        else {
            throw new AccessForbiddenException("SSH key", keyId);
        }
    }

    /**
     * Deletes all the ssh keys of a user
     *
     * @param userId the ID of the user.
     */
    public void deleteAllByUserId(Long userId) {
        userSshPublicKeyRepository.deleteAllByUserId(userId);
    }
}
