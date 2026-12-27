package de.tum.cit.aet.artemis.shared;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Chooses the ports on which the servers of the test contexts listen.
 */
public final class TestPorts {

    private static final int FIRST_PORT = 20_000;

    /** From this port on, Linux takes ports for outgoing connections and for the published ports of containers. */
    private static final int END_OF_PORTS = 32_768;

    private static final int MAX_ATTEMPTS = 100;

    private static final Set<Integer> CHOSEN_PORTS = ConcurrentHashMap.newKeySet();

    private TestPorts() {
    }

    /**
     * Finds a free port that stays free. A context binds its ports several seconds after they were chosen, and meanwhile any connection to the database could take over a
     * port that the operating system uses for outgoing connections.
     *
     * @return a port that no other context of this run gets
     */
    public static int findFreePort() {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            int port = ThreadLocalRandom.current().nextInt(FIRST_PORT, END_OF_PORTS);
            if (CHOSEN_PORTS.add(port) && isFree(port)) {
                return port;
            }
        }
        throw new IllegalStateException("No free port between " + FIRST_PORT + " and " + END_OF_PORTS);
    }

    private static boolean isFree(int port) {
        try (ServerSocket _ = new ServerSocket(port)) {
            return true;
        }
        catch (IOException _) {
            return false;
        }
    }
}
