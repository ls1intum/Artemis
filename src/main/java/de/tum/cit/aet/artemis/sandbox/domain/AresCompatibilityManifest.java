package de.tum.cit.aet.artemis.sandbox.domain;

import java.lang.module.ModuleDescriptor;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import de.tum.cit.aet.artemis.sandbox.util.SecurityPolicySchema;

/**
 * Which policy-format versions and policy fields each Ares release accepts (decision B10 of Ares2 issue #386).
 * <p>
 * Ares fails every test if the policy contains a field the pinned release does not know (decision A3). Before Artemis pins a release, it therefore checks
 * every policy file of the exercise against the entry of that release. The Ares version and the policy-format version
 * ({@code thisPolicyFileCompliesToThePolicyVersion}) are different numbers, so both are checked.
 * <p>
 * The manifest only knows which fields exist, not which values they accept; the values are checked by {@link SecurityPolicySchema} for the release it was
 * verified against. A release that the manifest does not list cannot be checked and is reported as {@link CompatibilityVerdict#UNVERIFIED}.
 * <p>
 * The file format is documented in {@code sandbox/ares-compatibility.yml}.
 */
public record AresCompatibilityManifest(Map<String, AresRelease> releases) {

    /** The version of the manifest format this class reads. */
    static final int MANIFEST_VERSION = 1;

    /** Stands for every entry of a list of mappings in a field path. */
    static final String LIST_ENTRY = "[]";

    private static final String FORMAT_VERSION_KEY = "thisPolicyFileCompliesToThePolicyVersion";

    private static final AresCompatibilityManifest EMPTY = new AresCompatibilityManifest(Map.of());

    /**
     * @param releases what each Ares release accepts, by its version
     */
    public AresCompatibilityManifest {
        releases = Collections.unmodifiableMap(new LinkedHashMap<>(releases));
    }

    /**
     * @return a manifest that lists no release, so every release is {@link CompatibilityVerdict#UNVERIFIED}
     */
    public static AresCompatibilityManifest empty() {
        return EMPTY;
    }

    /**
     * Reads a manifest.
     *
     * @param yaml the content of the manifest file
     * @return the manifest
     * @throws IllegalArgumentException if the content is not a valid manifest
     */
    public static AresCompatibilityManifest parse(String yaml) {
        Object document;
        try {
            LoaderOptions options = new LoaderOptions();
            options.setAllowDuplicateKeys(false);
            document = new Yaml(new SafeConstructor(options)).load(yaml);
        }
        catch (YAMLException e) {
            throw new IllegalArgumentException("The compatibility manifest is not valid YAML", e);
        }
        if (!(document instanceof Map<?, ?> root)) {
            throw new IllegalArgumentException("The compatibility manifest must be a mapping");
        }
        if (!Integer.valueOf(MANIFEST_VERSION).equals(root.get("manifestVersion"))) {
            throw new IllegalArgumentException("The compatibility manifest must declare manifestVersion " + MANIFEST_VERSION);
        }
        if (!(root.get("releases") instanceof List<?> entries)) {
            throw new IllegalArgumentException("The compatibility manifest must list its releases");
        }
        Map<String, AresRelease> releases = new LinkedHashMap<>();
        for (Object entry : entries) {
            AresRelease release = parseRelease(entry);
            if (releases.put(release.aresVersion(), release) != null) {
                throw new IllegalArgumentException("The compatibility manifest lists Ares " + release.aresVersion() + " twice");
            }
        }
        return new AresCompatibilityManifest(releases);
    }

    private static AresRelease parseRelease(@Nullable Object entry) {
        if (!(entry instanceof Map<?, ?> release) || !(release.get("aresVersion") instanceof String aresVersion) || aresVersion.isBlank()) {
            throw new IllegalArgumentException("Every release of the compatibility manifest needs an aresVersion");
        }
        List<String> upgradeNotes = parseUpgradeNotes(aresVersion, release.get("upgradeNotes"));
        // A release may only state what changes on an upgrade: it then cannot be checked, like a release the manifest does not list. The format versions and
        // the fields are only meaningful together, so a release states both or neither.
        boolean statesFormatVersions = release.containsKey("policyFormatVersions");
        boolean statesFields = release.containsKey("fields");
        if (!statesFormatVersions && !statesFields) {
            if (upgradeNotes.isEmpty()) {
                throw new IllegalArgumentException("Ares " + aresVersion + " needs policyFormatVersions and fields, or upgradeNotes");
            }
            return new AresRelease(aresVersion, 0, 0, Set.of(), upgradeNotes);
        }
        if (!(release.get("policyFormatVersions") instanceof Map<?, ?> formatVersions) || !(formatVersions.get("minimum") instanceof Integer minimum)
                || !(formatVersions.get("maximum") instanceof Integer maximum) || minimum < 1 || maximum < minimum) {
            throw new IllegalArgumentException("Ares " + aresVersion + " needs policyFormatVersions with a minimum of at least 1 and a maximum not below it");
        }
        if (!(release.get("fields") instanceof List<?> fieldEntries) || fieldEntries.isEmpty()) {
            throw new IllegalArgumentException("Ares " + aresVersion + " needs a list of fields");
        }
        Set<String> fields = new LinkedHashSet<>();
        for (Object field : fieldEntries) {
            if (!(field instanceof String path) || path.isBlank() || path.startsWith(".") || path.endsWith(".")) {
                throw new IllegalArgumentException("Ares " + aresVersion + " lists an invalid field: " + field);
            }
            fields.add(path);
        }
        return new AresRelease(aresVersion, minimum, maximum, Collections.unmodifiableSet(fields), upgradeNotes);
    }

    private static List<String> parseUpgradeNotes(String aresVersion, @Nullable Object notes) {
        if (notes == null) {
            return List.of();
        }
        if (!(notes instanceof List<?> noteEntries) || noteEntries.isEmpty()) {
            throw new IllegalArgumentException("Ares " + aresVersion + " needs a non-empty list of upgradeNotes, or none");
        }
        List<String> upgradeNotes = new ArrayList<>();
        for (Object note : noteEntries) {
            if (!(note instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException("Ares " + aresVersion + " lists an invalid upgrade note: " + note);
            }
            upgradeNotes.add(text.strip());
        }
        return List.copyOf(upgradeNotes);
    }

    /**
     * @param aresVersion an Ares release
     * @return what the release accepts; empty if the manifest does not list it
     */
    public Optional<AresRelease> release(String aresVersion) {
        return Optional.ofNullable(releases.get(aresVersion));
    }

    /**
     * Checks whether an Ares release accepts a policy file.
     *
     * @param aresVersion the release to pin
     * @param policy      the content of the policy file
     * @return the result; {@link CompatibilityVerdict#UNVERIFIED} if the manifest does not list the release or does not state what it accepts, the file cannot be read as a policy,
     *         or it declares no
     *         whole number as its format version, because then another check reports the problem
     */
    public CompatibilityCheck check(String aresVersion, String policy) {
        Optional<AresRelease> release = release(aresVersion).filter(AresRelease::checkable);
        if (release.isEmpty()) {
            return CompatibilityCheck.UNVERIFIED;
        }
        Optional<Object> tree = SecurityPolicySchema.readTree(policy);
        if (tree.isEmpty() || !(tree.get() instanceof Map<?, ?> root) || !(root.get(FORMAT_VERSION_KEY) instanceof BigInteger formatVersion)) {
            return CompatibilityCheck.UNVERIFIED;
        }
        Set<String> unsupportedFields = new LinkedHashSet<>();
        collectUnsupportedFields(root, "", release.get().fields(), unsupportedFields);
        BigInteger unsupportedFormatVersion = null;
        if (formatVersion.compareTo(BigInteger.valueOf(release.get().minimumFormatVersion())) < 0
                || formatVersion.compareTo(BigInteger.valueOf(release.get().maximumFormatVersion())) > 0) {
            unsupportedFormatVersion = formatVersion;
        }
        if (unsupportedFields.isEmpty() && unsupportedFormatVersion == null) {
            return CompatibilityCheck.COMPATIBLE;
        }
        return new CompatibilityCheck(CompatibilityVerdict.INCOMPATIBLE, List.copyOf(unsupportedFields), unsupportedFormatVersion);
    }

    /**
     * What an instructor has to check when an exercise moves from one Ares release to a newer one: the upgrade notes of every listed release after the
     * current one up to and including the target, oldest release first. A move to an older or the same release has nothing to check.
     *
     * @param currentVersion the release the exercise pins now; null if it pins none or the pinned version cannot be read, then only the notes of the target
     *                           count, because Artemis cannot tell which releases the exercise skips
     * @param targetVersion  the release the exercise moves to
     * @return the notes, in the order the releases follow each other; empty if a version is not a valid version number
     */
    public List<String> upgradeNotes(@Nullable String currentVersion, String targetVersion) {
        Optional<ModuleDescriptor.Version> target = parseVersion(targetVersion);
        if (target.isEmpty()) {
            return List.of();
        }
        if (currentVersion == null || parseVersion(currentVersion).isEmpty()) {
            return release(targetVersion).map(AresRelease::upgradeNotes).orElse(List.of());
        }
        ModuleDescriptor.Version current = parseVersion(currentVersion).orElseThrow();
        return releases.values().stream().filter(release -> !release.upgradeNotes().isEmpty())
                .flatMap(release -> parseVersion(release.aresVersion()).filter(version -> version.compareTo(current) > 0 && version.compareTo(target.get()) <= 0)
                        .map(version -> Map.entry(version, release.upgradeNotes())).stream())
                .sorted(Map.Entry.comparingByKey()).flatMap(entry -> entry.getValue().stream()).toList();
    }

    private static Optional<ModuleDescriptor.Version> parseVersion(String version) {
        try {
            return Optional.of(ModuleDescriptor.Version.parse(version));
        }
        catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    /**
     * Walks the policy and records every field the release does not accept. The fields below an unknown field are not recorded, because the outermost one
     * already tells the instructor what to remove. A key that itself contains the path notation is never accepted, so that a literal key like
     * {@code a.b} at the root cannot pass as the nested field {@code b} of {@code a}.
     */
    private static void collectUnsupportedFields(Map<?, ?> mapping, String prefix, Set<String> acceptedFields, Set<String> unsupportedFields) {
        for (Map.Entry<?, ?> entry : mapping.entrySet()) {
            String key = String.valueOf(entry.getKey());
            String path = prefix + key;
            if (key.contains(".") || key.contains(LIST_ENTRY) || !acceptedFields.contains(path)) {
                unsupportedFields.add(path);
                continue;
            }
            collectUnsupportedFieldsOfValue(entry.getValue(), path, acceptedFields, unsupportedFields);
        }
    }

    private static void collectUnsupportedFieldsOfValue(@Nullable Object value, String path, Set<String> acceptedFields, Set<String> unsupportedFields) {
        if (value instanceof Map<?, ?> nested) {
            collectUnsupportedFields(nested, path + ".", acceptedFields, unsupportedFields);
        }
        else if (value instanceof List<?> entries) {
            for (Object listEntry : entries) {
                if (listEntry instanceof Map<?, ?> nested) {
                    collectUnsupportedFields(nested, path + LIST_ENTRY + ".", acceptedFields, unsupportedFields);
                }
            }
        }
    }
}
