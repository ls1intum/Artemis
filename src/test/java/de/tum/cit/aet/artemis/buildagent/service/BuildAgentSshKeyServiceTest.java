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
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.NamedParameterSpec;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.sshd.common.config.keys.AuthorizedKeyEntry;
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyPairResourceWriter;
import org.apache.sshd.common.util.security.SecurityUtils;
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
        Path privateKey = keyDirectory.resolve("artemis-build-agent-ecdsa-p521");
        // The identities that earlier versions left in the folder: an RSA key, and the Ed25519 key of the version before this one
        Path rsaIdentity = keyDirectory.resolve("id_rsa");
        Path ed25519Identity = keyDirectory.resolve("artemis-build-agent-ed25519");
        writeIdentity(rsaIdentity, KeyPairGenerator.getInstance("RSA").generateKeyPair());
        KeyPairGenerator ed25519Generator = SecurityUtils.getKeyPairGenerator(SecurityUtils.EDDSA);
        ed25519Generator.initialize(NamedParameterSpec.ED25519);
        writeIdentity(ed25519Identity, ed25519Generator.generateKeyPair());
        byte[] rsaIdentityBefore = Files.readAllBytes(rsaIdentity);
        byte[] ed25519IdentityBefore = Files.readAllBytes(ed25519Identity);
        service.applicationReady();
        String previousPublicKey = service.getPublicKeyAsString();
        service.applicationReady();

        assertThat(Files.readAllBytes(rsaIdentity)).containsExactly(rsaIdentityBefore);
        assertThat(Files.readAllBytes(ed25519Identity)).containsExactly(ed25519IdentityBefore);
        assertThat(service.getPublicKeyAsString()).startsWith("ecdsa-sha2-nistp521 ").isNotEqualTo(previousPublicKey);
        if (privateKey.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertThat(Files.getPosixFilePermissions(privateKey)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
        }
        PublicKey publishedKey = AuthorizedKeyEntry.parseAuthorizedKeyEntry(service.getPublicKeyAsString()).resolvePublicKey(null, null, null);
        assertThat(publishedKey).isInstanceOfSatisfying(ECPublicKey.class, key -> assertThat(key.getParams().getOrder().bitLength()).isEqualTo(521));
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
        // The agent authenticated, and with nothing but the new key: neither of the two older identities was offered
        assertThat(offeredKeys).containsOnly(publishedKey);
    }

    private static void writeIdentity(Path file, KeyPair keyPair) throws Exception {
        try (OutputStream outputStream = Files.newOutputStream(file)) {
            new OpenSSHKeyPairResourceWriter().writePrivateKey(keyPair, null, null, outputStream);
        }
    }
}
