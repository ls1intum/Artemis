package de.tum.cit.aet.artemis.localvc.service.sshuserkeys;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.apache.sshd.common.config.keys.AuthorizedKeyEntry;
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
     * The longest public key line, in characters, that the database column holds. Keys of the accepted types are shorter, apart from RSA keys far beyond 4096 bits
     * and lines with a very long comment.
     */
    private static final int MAX_PUBLIC_KEY_LENGTH = 1000;

    private final UserSshPublicKeyRepository userSshPublicKeyRepository;

    public UserSshPublicKeyService(UserSshPublicKeyRepository userSshPublicKeyRepository) {
        this.userSshPublicKeyRepository = userSshPublicKeyRepository;
    }

    /**
     * Registers an SSH public key for a user. Only the key types and sizes that {@link SshPublicKeyTypes} accepts can be added, and no certificates.
     * The key line must fit into the database column. Keys must have a unique SHA-512 fingerprint. The error for a duplicate is the same regardless of which user
     * owns it.
     * A user can have at most {@link #MAX_KEYS_PER_USER} keys and an expiry date must not lie in the past.
     *
     * @param user         the {@link User} for whom the SSH key is being created.
     * @param keyEntry     the {@link AuthorizedKeyEntry} containing the SSH public key details, used to resolve the {@link PublicKey}.
     * @param sshPublicKey the {@link UserSshPublicKey} object containing metadata about the SSH key such as the key itself, label, and expiry date.
     */
    public void createSshKeyForUser(User user, AuthorizedKeyEntry keyEntry, UserSshPublicKeyDTO sshPublicKey) throws GeneralSecurityException, IOException {
        PublicKey publicKey = keyEntry.resolvePublicKey(null, null, null);
        switch (SshPublicKeyTypes.classify(publicKey)) {
            case CERTIFICATE_NOT_ACCEPTED ->
                throw new BadRequestAlertException("Certificates are not accepted, add the public key itself", "SSH key", "certificateNotAccepted", true);
            case RSA_KEY_TOO_SHORT ->
                throw new BadRequestAlertException("RSA keys need at least " + SshPublicKeyTypes.MINIMUM_RSA_KEY_BITS + " bits", "SSH key", "rsaKeyTooShort", true);
            case KEY_TYPE_NOT_ACCEPTED -> throw new BadRequestAlertException("Only ECDSA keys on P-384 or P-521 and RSA keys are accepted", "SSH key", "keyTypeNotAccepted", true);
            case ACCEPTED -> {
                // continue with the checks below
            }
        }
        if (sshPublicKey.publicKey().length() > MAX_PUBLIC_KEY_LENGTH) {
            throw new BadRequestAlertException("The key is longer than " + MAX_PUBLIC_KEY_LENGTH + " characters", "SSH key", "keyTooLong", true);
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
        newUserSshPublicKey.setPublicKey(sshPublicKey.publicKey());
        newUserSshPublicKey.setKeyHash(keyHash);
        setLabelForKey(newUserSshPublicKey, sshPublicKey.label());
        newUserSshPublicKey.setCreationDate(ZonedDateTime.now());

        if (sshPublicKey.expiryDate() != null) {
            var expiryDate = sshPublicKey.expiryDate().withHour(3).withMinute(0).withSecond(0).withNano(0).plusDays(1);
            newUserSshPublicKey.setExpiryDate(expiryDate);
        }

        userSshPublicKeyRepository.saveWithUserLimit(newUserSshPublicKey, MAX_KEYS_PER_USER);
    }

    /**
     * Sets the label for the provided SSH public key. If the given label is null or empty,
     * the label is extracted from the public key or defaults to a predefined value.
     *
     * @param newSshPublicKey the {@link UserSshPublicKey} for which the label is being set.
     * @param label           the label to assign to the SSH key, or null/empty to use the default logic.
     * @throws BadRequestAlertException if the key label is longer than 50 characters
     */
    private void setLabelForKey(UserSshPublicKey newSshPublicKey, String label) {
        if (StringUtils.isBlank(label)) {
            String[] parts = newSshPublicKey.getPublicKey().split("\\s+");

            // we are only interested in the comment of the key. A typical key looks like this, the key prefix, the actual key and then the comment:
            // ssh-rsa AAAAB3NzaC1yc2EAAAADAYVTLQ== comment
            if (parts.length >= 3) {
                label = String.join(" ", Arrays.copyOfRange(parts, 2, parts.length));
            }
            else {
                label = "Key " + (userSshPublicKeyRepository.findAllByUserId(newSshPublicKey.getUserId()).size() + 1);
            }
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
