package de.tum.cit.aet.artemis.localci.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import org.jspecify.annotations.Nullable;

/** A short-lived placement hint. No job data, container identifiers or permissions travel with it. */
public record GradlePoolSnapshot(String agent, int capacity, List<String> images, List<String> ready, Instant expires) {

    /** Use the same whitespace-free short name in announcements and assignments. */
    public static String encodedName(String name) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(name.getBytes(StandardCharsets.UTF_8));
    }

    /** The Go agent uses the same format. Image references cannot contain commas or spaces. */
    public static String announcement(String name, int capacity, List<String> images, List<String> ready) {
        return "pool " + encodedName(name) + " " + capacity + " " + String.join(",", images) + " " + String.join(",", ready);
    }

    /** Ignore malformed announcements. Expire after three missed five-second updates using the receiver's clock. */
    public static @Nullable GradlePoolSnapshot parse(String message, Instant now) {
        String[] parts = message.split(" ", -1);
        if (parts.length != 5 || !"pool".equals(parts[0]) || parts[1].isEmpty()) {
            return null;
        }
        try {
            int capacity = Integer.parseInt(parts[2]);
            return capacity > 0 ? new GradlePoolSnapshot(parts[1], capacity, List.of(parts[3].split(",")), List.of(parts[4].split(",")), now.plusSeconds(15)) : null;
        }
        catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** A plus sign denotes the tuned JVM profile, a minus sign the original image settings. */
    public long readyCopies(String image) {
        return ready.stream().filter(profile -> profile.equals("+" + image) || profile.equals("-" + image)).count();
    }
}
