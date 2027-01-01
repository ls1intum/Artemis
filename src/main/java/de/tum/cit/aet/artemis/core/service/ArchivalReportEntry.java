package de.tum.cit.aet.artemis.core.service;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;

public class ArchivalReportEntry {

    @Nullable
    private final Long exerciseId;

    private final String exerciseType;

    private final String exerciseName;

    private final int participants;

    private final int successfulExports;

    private final int participantsWithoutSubmission;

    private final int failedExports;

    private ArchivalReportEntry(@Nullable Long exerciseId, String exerciseType, String exerciseName, int participants, int successfulExports, int participantsWithoutSubmission,
            int failedExports) {
        this.exerciseId = exerciseId;
        this.exerciseType = exerciseType;
        this.exerciseName = exerciseName;
        this.participants = participants;
        this.successfulExports = successfulExports;
        this.participantsWithoutSubmission = participantsWithoutSubmission;
        this.failedExports = failedExports;
    }

    /**
     * Generates a new entry with the given data
     */
    public ArchivalReportEntry(@Nullable Exercise exercise, String exerciseName, int participants, int successfulExports, int participantsWithoutSubmission, int failedExports) {
        this(exercise == null ? null : exercise.getId(), exercise == null ? "" : exercise.getClass().getSimpleName(), exerciseName, participants, successfulExports,
                participantsWithoutSubmission, failedExports);
    }

    /**
     * Shortcut for {@link ArchivalReportEntry} but calculates the amount of fails
     */
    public ArchivalReportEntry(Exercise exercise, String exerciseName, int participants, int successfulExports, int participantsWithoutSubmission) {
        this(exercise, exerciseName, participants, successfulExports, participantsWithoutSubmission, participants - successfulExports - participantsWithoutSubmission);
    }

    /**
     * Generates an entry for a programming exercise, none of whose repositories can be missing
     *
     * @param exerciseId        the id of the programming exercise
     * @param exerciseName      the name to report
     * @param repositories      the number of repositories to export
     * @param successfulExports the number of exported repositories
     * @return the entry
     */
    public static ArchivalReportEntry ofProgrammingExercise(long exerciseId, String exerciseName, int repositories, int successfulExports) {
        return new ArchivalReportEntry(exerciseId, "ProgrammingExercise", exerciseName, repositories, successfulExports, 0, repositories - successfulExports);
    }

    /**
     * @return a line of a csv file for this entry
     */
    @Override
    public String toString() {
        return (exerciseId != null ? exerciseId : "") + "," + exerciseType + "," + exerciseName + "," + participants + "," + successfulExports + "," + participantsWithoutSubmission
                + "," + failedExports;
    }

    /**
     * @return the headline of a csv file containing entries of this class
     */
    public static String getHeadline() {
        return "id,type,name,participants,successful exports,participants without submission,failed exports";
    }
}
