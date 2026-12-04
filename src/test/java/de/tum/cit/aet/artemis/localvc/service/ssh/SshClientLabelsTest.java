package de.tum.cit.aet.artemis.localvc.service.ssh;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SshClientLabelsTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "SSH-2.0-OpenSSH_9.6p1 Ubuntu-3ubuntu13.5|OpenSSH_9.6", "SSH-2.0-OpenSSH_10.0|OpenSSH_10.0", "SSH-2.0-OpenSSH_8.9p1|OpenSSH_8.9",
            "SSH-2.0-OpenSSH_for_Windows_9.5|OpenSSH_for_Windows_9.5", "SSH-2.0-PuTTY_Release_0.83|PuTTY_0.83", "SSH-2.0-libssh_0.10.6|libssh", "SSH-2.0-libssh2_1.11.0|libssh2",
            "SSH-2.0-SSHJ_0.38.0|SSHJ", "SSH-2.0-JSCH-0.2.17|JSch", "SSH-2.0-APACHE-SSHD-2.20.1|Apache-MINA", "SSH-2.0-Go|Go", "SSH-2.0-paramiko_3.4.0|Paramiko",
            "SSH-2.0-dropbear_2022.83|Dropbear", "SSH-2.0-SomethingElse_1.0|other" })
    void knownClientsAreReducedToProductAndVersion(String identification, String expected) {
        assertThat(SshClientLabels.labelOf(identification)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "SSH-2.0-Gopher|other", "SSH-2.0-Go_1.2|other", "SSH-2.0-libsshx_1|other", "SSH-2.0-OpenSSH_|other", "SSH-2.0-OpenSSH_9|other",
            "SSH-2.0-OpenSSH_123.4|other", "SSH-2.0-OpenSSH_9.123|other", "SSH-2.0-PuTTY_Release_0.1234|other", "SSH-2.0-xOpenSSH_9.6|other", "SSH-2.0-|other" })
    void lookalikesAndIncompleteVersionsAreOther(String identification, String expected) {
        assertThat(SshClientLabels.labelOf(identification)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "SSH-1.99-OpenSSH_3.9|unknown", "SSH-1.5-Foo|unknown", "OpenSSH_9.6|unknown", "HTTP/1.1 200 OK|unknown", "ssh-2.0-OpenSSH_9.6|unknown" })
    void anythingThatIsNotAnSsh2IdentificationIsUnknown(String identification, String expected) {
        assertThat(SshClientLabels.labelOf(identification)).isEqualTo(expected);
    }

    @Test
    void missingAndEmptyIdentificationsAreUnknown() {
        assertThat(SshClientLabels.labelOf(null)).isEqualTo("unknown");
        assertThat(SshClientLabels.labelOf("")).isEqualTo("unknown");
        assertThat(SshClientLabels.labelOf("SSH-2.0")).isEqualTo("unknown");
    }

    @Test
    void nothingTheClientControlsEndsUpInTheLabelExceptTheVersionDigits() {
        // A comment after the software version, a very long string, control characters and non-ASCII text must not become part of a label.
        assertThat(SshClientLabels.labelOf("SSH-2.0-OpenSSH_9.6 \r\nX-Injected: 1\u0000‮")).isEqualTo("OpenSSH_9.6");
        assertThat(SshClientLabels.labelOf("SSH-2.0-" + "A".repeat(100_000))).isEqualTo("other");
        assertThat(SshClientLabels.labelOf("SSH-2.0-OpenSSH_9.6" + "9".repeat(100_000))).isEqualTo("other");
        assertThat(SshClientLabels.labelOf("SSH-2.0-OpenSSH_" + "9".repeat(100_000) + ".6")).isEqualTo("other");
        assertThat(SshClientLabels.labelOf("SSH-2.0-äöü‮😀\u0000")).isEqualTo("other");
        assertThat(SshClientLabels.labelOf("SSH-2.0-OpenSSH_9.6\u0000x")).isEqualTo("OpenSSH_9.6");
    }

    @Test
    void versionsWithLeadingZerosAreNormalised() {
        assertThat(SshClientLabels.labelOf("SSH-2.0-OpenSSH_09.06")).isEqualTo("OpenSSH_9.6");
    }

    @Test
    void theLabelsOfAllClientsStayInASmallClosedSet() {
        // OpenSSH and PuTTY carry a version of at most two digits each, so even a client that tries every version creates a bounded number of labels.
        var labels = new HashSet<String>();
        for (int major = 0; major < 1000; major++) {
            labels.add(SshClientLabels.labelOf("SSH-2.0-OpenSSH_" + major + ".1"));
        }
        assertThat(labels).hasSizeLessThanOrEqualTo(101);
    }
}
