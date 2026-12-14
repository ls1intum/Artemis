package de.tum.cit.aet.artemis.buildagent.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_BUILDAGENT;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import jakarta.annotation.PostConstruct;

import org.apache.sshd.common.cipher.ECCurves;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyEncryptionContext;
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyPairResourceWriter;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.service.TempFileUtilService;

@Lazy(false)
@Service
@Profile(PROFILE_BUILDAGENT)
public class BuildAgentSshKeyService {

    private static final Logger log = LoggerFactory.getLogger(BuildAgentSshKeyService.class);

    /**
     * The file of the private key. Its name says the algorithm, so that the file of an earlier version, which used another algorithm, is a different file: it stays where
     * it is and is not read.
     */
    static final String PRIVATE_KEY_FILENAME = "artemis-build-agent-ecdsa-p521";

    private final TempFileUtilService tempFileUtilService;

    private KeyPair keyPair;

    @Value("${artemis.version-control.ssh-private-key-folder-path:#{null}}")
    private Optional<Path> gitSshPrivateKeyPath;

    @Value("${artemis.version-control.build-agent-use-ssh:false}")
    private boolean useSshForBuildAgent;

    public BuildAgentSshKeyService(TempFileUtilService tempFileUtilService) {
        this.tempFileUtilService = tempFileUtilService;
    }

    /**
     * Generates the SSH key pair and writes the private key when the application is started and the build agents should use SSH for their git operations.
     * EventListener cannot be used here, as the bean is lazy
     * <a href="https://docs.spring.io/spring-framework/reference/core/beans/context-introduction.html#context-functionality-events-annotation">Spring Docs</a>
     */
    @PostConstruct
    public void applicationReady() throws IOException {
        if (!useSshForBuildAgent) {
            return;
        }

        log.info("Using SSH for build agent authentication.");

        if (gitSshPrivateKeyPath.isEmpty()) {
            throw new RuntimeException("No SSH private key folder was set but should use SSH for build agent authentication.");
        }

        Path keyDirectory = gitSshPrivateKeyPath.orElseThrow();
        try {
            // Use the SSHD provider so the OpenSSH writer can encode the generated private key.
            KeyPairGenerator generator = SecurityUtils.getKeyPairGenerator(KeyUtils.EC_ALGORITHM);
            generator.initialize(ECCurves.nistp521.getParameters());
            KeyPair newKeyPair = generator.generateKeyPair();
            writePrivateKey(keyDirectory, newKeyPair);
            keyPair = newKeyPair;
        }
        catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not generate the build agent SSH identity", e);
        }
    }

    private void writePrivateKey(Path directory, KeyPair newKeyPair) throws IOException, GeneralSecurityException {
        Path temporaryKey = tempFileUtilService.createTempFile(directory, ".build-agent-key-", ".tmp", ownerOnlyPermissions(directory.getFileSystem()));
        try {
            try (OutputStream outputStream = Files.newOutputStream(temporaryKey)) {
                new OpenSSHKeyPairResourceWriter().writePrivateKey(newKeyPair, null, new OpenSSHKeyEncryptionContext(), outputStream);
            }
            TempFileUtilService.publishAtomically(temporaryKey, directory.resolve(PRIVATE_KEY_FILENAME));
        }
        finally {
            Files.deleteIfExists(temporaryKey);
        }
    }

    static FileAttribute<?> ownerOnlyPermissions(FileSystem fileSystem) throws IOException {
        if (fileSystem.supportedFileAttributeViews().contains("posix")) {
            return PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"));
        }

        // Windows uses an access-control list in place of a POSIX mode.
        var owner = fileSystem.getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name"));
        var ownerAccess = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner).setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();
        return new InitialAcl(List.of(ownerAccess));
    }

    private record InitialAcl(List<AclEntry> value) implements FileAttribute<List<AclEntry>> {

        @Override
        public String name() {
            return "acl:acl";
        }
    }

    /**
     * Returns the formatted SSH public key.
     * If SSH is not used for the build agent, it returns {@code null}.
     *
     * @return the public key
     */
    public String getPublicKeyAsString() {
        if (!useSshForBuildAgent) {
            return null;
        }

        OpenSSHKeyPairResourceWriter writer = new OpenSSHKeyPairResourceWriter();
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            writer.writePublicKey(keyPair, null, outputStream);
            return outputStream.toString();
        }
        catch (IOException | GeneralSecurityException e) {
            throw new RuntimeException(e);
        }
    }
}
