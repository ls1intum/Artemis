package de.tum.cit.aet.artemis.localvc.service.ssh;

import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reduces what an SSH client announces about itself to a short label from a closed set, so that it can be used as a metric tag. The identification string is chosen by the
 * client. Only explicitly listed versions of OpenSSH and PuTTY receive a version label. Other known products have one label each.
 * Distribution suffixes, patch levels and comments are dropped.
 */
final class SshClientLabels {

    /** The label for a client that did not announce a usable identification string. */
    static final String UNKNOWN = "unknown";

    /** The label for a client of a product that is not listed here. */
    static final String OTHER = "other";

    /** Every SSH 2 client starts its identification string with this protocol version. */
    private static final String PROTOCOL_PREFIX = "SSH-2.0-";

    /** RFC 4253 limits the identification string to 255 characters, so nothing longer is looked at. */
    private static final int MAX_IDENTIFICATION_LENGTH = 255;

    private static final Pattern OPENSSH = Pattern.compile("OpenSSH_(\\d{1,2})\\.(\\d{1,2})(?!\\d)");

    /** The OpenSSH of Windows announces itself differently and lags behind the upstream version, so it is told apart. */
    private static final Pattern OPENSSH_FOR_WINDOWS = Pattern.compile("OpenSSH_for_Windows_(\\d{1,2})\\.(\\d{1,2})(?!\\d)");

    private static final Pattern PUTTY = Pattern.compile("PuTTY_Release_(\\d{1,2})\\.(\\d{1,3})(?!\\d)");

    private static final Set<String> OPENSSH_VERSIONS = Set.of("8.9", "9.0", "9.1", "9.2", "9.3", "9.4", "9.5", "9.6", "9.7", "9.8", "9.9", "10.0", "10.1", "10.2", "10.3", "10.4",
            "10.5");

    private static final Set<String> PUTTY_VERSIONS = Set.of("0.78", "0.79", "0.80", "0.81", "0.82", "0.83");

    /** A product and the start of the software version that announces it. The first match wins, so a prefix must come before every prefix that it starts with. */
    private record Product(String prefix, String label) {
    }

    private static final List<Product> PRODUCTS = List.of(new Product("libssh2_", "libssh2"), new Product("libssh_", "libssh"), new Product("SSHJ_", "SSHJ"),
            new Product("JSCH-", "JSch"), new Product("APACHE-SSHD-", "Apache-MINA"), new Product("paramiko_", "Paramiko"), new Product("dropbear_", "Dropbear"));

    private SshClientLabels() {
    }

    /**
     * Returns the label of a client.
     *
     * @param clientVersion the identification string that the client sent, for example {@code SSH-2.0-OpenSSH_9.6p1 Ubuntu-3ubuntu13.5}, or null
     * @return {@code OpenSSH_<major>.<minor>}, {@code OpenSSH_for_Windows_<major>.<minor>} or {@code PuTTY_<major>.<minor>}, the name of another known product, {@link #OTHER} or
     *         {@link #UNKNOWN}
     */
    static String labelOf(String clientVersion) {
        if (clientVersion == null || !clientVersion.regionMatches(0, PROTOCOL_PREFIX, 0, PROTOCOL_PREFIX.length())) {
            return UNKNOWN;
        }
        int end = Math.min(clientVersion.length(), MAX_IDENTIFICATION_LENGTH);
        // The software version ends at the first space, after which the sender may put any comment
        int space = clientVersion.indexOf(' ');
        String software = clientVersion.substring(PROTOCOL_PREFIX.length(), space >= 0 && space < end ? space : end);
        Matcher openSsh = OPENSSH.matcher(software);
        if (openSsh.lookingAt()) {
            return versionLabel("OpenSSH", openSsh, OPENSSH_VERSIONS);
        }
        Matcher openSshForWindows = OPENSSH_FOR_WINDOWS.matcher(software);
        if (openSshForWindows.lookingAt()) {
            return versionLabel("OpenSSH_for_Windows", openSshForWindows, OPENSSH_VERSIONS);
        }
        Matcher putty = PUTTY.matcher(software);
        if (putty.lookingAt()) {
            return versionLabel("PuTTY", putty, PUTTY_VERSIONS);
        }
        if ("Go".equals(software)) {
            return "Go";
        }
        for (Product product : PRODUCTS) {
            if (software.startsWith(product.prefix())) {
                return product.label();
            }
        }
        return OTHER;
    }

    private static String versionLabel(String product, Matcher matcher, Set<String> allowedVersions) {
        String version = Integer.parseInt(matcher.group(1)) + "." + Integer.parseInt(matcher.group(2));
        return allowedVersions.contains(version) ? product + "_" + version : OTHER;
    }
}
