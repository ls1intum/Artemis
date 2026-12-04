package de.tum.cit.aet.artemis.localvc.service.ssh;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reduces what an SSH client announces about itself to a short label from a closed set, so that it can be used as a metric tag. The identification string is chosen by the
 * client, so it is never used as it is: a hostile client could otherwise create any number of metric series. Only the product and, for the products that matter for key
 * exchange support, the major and minor version are kept. A version with more digits than any release has is not a version and counts as another product. Everything else, such as
 * distribution suffixes, patch levels and comments, is dropped.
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
            return "OpenSSH_" + Integer.parseInt(openSsh.group(1)) + "." + Integer.parseInt(openSsh.group(2));
        }
        Matcher openSshForWindows = OPENSSH_FOR_WINDOWS.matcher(software);
        if (openSshForWindows.lookingAt()) {
            return "OpenSSH_for_Windows_" + Integer.parseInt(openSshForWindows.group(1)) + "." + Integer.parseInt(openSshForWindows.group(2));
        }
        Matcher putty = PUTTY.matcher(software);
        if (putty.lookingAt()) {
            return "PuTTY_" + Integer.parseInt(putty.group(1)) + "." + Integer.parseInt(putty.group(2));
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
}
