package de.tum.cit.aet.jplag;

/**
 * Settings for a single JPlag job. The threshold is a percentage and the optional base code directory is a child of the submission root.
 */
public record JobOptions(String language, double similarityThreshold, String baseCodeDirectory, boolean report) {
}
