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
import de.tum.cit.aet.artemis.programming.dto.CreateUserSshPublicKeyDTO;
import de.tum.cit.aet.artemis.programming.dto.GetUserSshPublicKeyDTO;
import de.tum.cit.aet.artemis.programming.repository.UserSshPublicKeyRepository;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class UserSshPublicKeyService {

    /**
     * The maximum number of SSH public keys a user can have registered at the same time.
     */
    public static final int MAX_KEYS_PER_USER = 50;

    private final UserSshPublicKeyRepository userSshPublicKeyRepository;

    public UserSshPublicKeyService(UserSshPublicKeyRepository userSshPublicKeyRepository) {
        this.userSshPublicKeyRepository = userSshPublicKeyRepository;
    }

    /**
     * Registers an SSH public key for a user. RSA keys, including certificates for an RSA key, are not accepted.
     * Keys must have a unique SHA-512 fingerprint. The error for a duplicate is the same regardless of which user owns it.
     * A user can have at most {@link #MAX_KEYS_PER_USER} keys and an expiry date must not lie in the past.
     *
     * @param user         the {@link User} for whom the SSH key is being created.
     * @param keyEntry     the {@link AuthorizedKeyEntry} containing the SSH public key details, used to resolve the {@link PublicKey}.
     * @param sshPublicKey the {@link UserSshPublicKey} object containing metadata about the SSH key such as the key itself, label, and expiry date.
     */
    public void createSshKeyForUser(User user, AuthorizedKeyEntry keyEntry, CreateUserSshPublicKeyDTO sshPublicKey) throws GeneralSecurityException, IOException {
        PublicKey publicKey = keyEntry.resolvePublicKey(null, null, null);
        if (SshPublicKeyTypes.isRsa(publicKey)) {
            throw new BadRequestAlertException("RSA keys are not accepted. Use an Ed25519 key.", "SSH key", "rsaKeyNotAllowed", true);
        }
        String keyHash = HashUtils.getSha512Fingerprint(publicKey);

        if (sshPublicKey.expiryDate() != null && sshPublicKey.expiryDate().isBefore(ZonedDateTime.now())) {
            throw new BadRequestAlertException("The expiry date of the key must not lie in the past", "SSH key", "keyExpiryDateInPast");
        }
        if (userSshPublicKeyRepository.findByKeyHash(keyHash).isPresent()) {
            throw new BadRequestAlertException("The key cannot be added", "SSH key", "keyNotAccepted");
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
            throw new BadRequestAlertException("Key label is too long", "SSH key", "keyLabelTooLong");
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
    public List<GetUserSshPublicKeyDTO> getAllSshKeysForUser(User user) {
        return getAllSshKeysForUser(user.getId());
    }

    /**
     * Retrieves all SSH public keys of a user.
     *
     * @param userId the id of the user
     * @return the user's SSH public keys
     */
    public List<GetUserSshPublicKeyDTO> getAllSshKeysForUser(long userId) {
        return userSshPublicKeyRepository.findAllByUserId(userId).stream().map(GetUserSshPublicKeyDTO::of).toList();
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
