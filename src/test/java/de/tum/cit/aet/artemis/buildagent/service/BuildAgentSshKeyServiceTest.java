package de.tum.cit.aet.artemis.buildagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.OutputStream;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.sshd.common.config.keys.AuthorizedKeyEntry;
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyPairResourceWriter;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.service.TempFileUtilService;

class BuildAgentSshKeyServiceTest {

    @Test
    void createsPrivateKeysWithAnOwnerOnlyAclOnNonPosixFileSystems() throws Exception {
        FileSystem fileSystem = mock(FileSystem.class);
        UserPrincipalLookupService lookup = mock(UserPrincipalLookupService.class);
        UserPrincipal owner = () -> "build-agent";
        when(fileSystem.supportedFileAttributeViews()).thenReturn(Set.of("acl"));
        when(fileSystem.getUserPrincipalLookupService()).thenReturn(lookup);
        when(lookup.lookupPrincipalByName(System.getProperty("user.name"))).thenReturn(owner);

        var attribute = BuildAgentSshKeyService.ownerOnlyPermissions(fileSystem);
        var expected = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner).setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();
        assertThat(attribute.name()).isEqualTo("acl:acl");
        assertThat(attribute.value()).isEqualTo(List.of(expected));
    }

    @Test
    void jgitAuthenticatesWithOnlyTheNewlyPublishedKeyAfterRestart(@TempDir Path keyDirectory) throws Exception {
        BuildAgentSshKeyService service = new BuildAgentSshKeyService(new TempFileUtilService(keyDirectory));
        ReflectionTestUtils.setField(service, "gitSshPrivateKeyPath", Optional.of(keyDirectory));
        ReflectionTestUtils.setField(service, "useSshForBuildAgent", true);
        Path privateKey = keyDirectory.resolve("artemis-build-agent-ed25519");
        Path oldIdentity = keyDirectory.resolve("id_rsa");
        try (OutputStream outputStream = Files.newOutputStream(oldIdentity)) {
            var legacyKey = KeyPairGenerator.getInstance("RSA").generateKeyPair();
            new OpenSSHKeyPairResourceWriter().writePrivateKey(legacyKey, null, null, outputStream);
        }
        byte[] previousPrivateKey = Files.readAllBytes(oldIdentity);
        service.applicationReady();
        String previousPublicKey = service.getPublicKeyAsString();
        service.applicationReady();

        assertThat(Files.readAllBytes(oldIdentity)).containsExactly(previousPrivateKey);
        assertThat(service.getPublicKeyAsString()).startsWith("ssh-ed25519 ").isNotEqualTo(previousPublicKey);
        if (privateKey.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertThat(Files.getPosixFilePermissions(privateKey)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
        }
        PublicKey publishedKey = AuthorizedKeyEntry.parseAuthorizedKeyEntry(service.getPublicKeyAsString()).resolvePublicKey(null, null, null);
        List<PublicKey> offeredKeys = new CopyOnWriteArrayList<>();
        try (SshServer server = SshServer.setUpDefaultServer()) {
            server.setHost("127.0.0.1");
            server.setPort(0);
            server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider());
            server.setPublickeyAuthenticator((_, key, _) -> {
                offeredKeys.add(key);
                return publishedKey.equals(key);
            });
            server.start();
            URI uri = URI.create("ssh://git@127.0.0.1:" + server.getPort());
            try (var factory = BuildJobGitService.getSshdSessionFactoryBuilder(Optional.of(keyDirectory.toString()), uri).build(null)) {
                var session = factory.getSession(new URIish(uri.toString()), new BuildJobGitService.CustomCredentialsProvider(), FS.DETECTED, 10000);
                session.disconnect();
            }
        }
        assertThat(offeredKeys).containsOnly(publishedKey);
    }
}
