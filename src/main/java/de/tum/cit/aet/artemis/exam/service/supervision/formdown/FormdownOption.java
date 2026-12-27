package de.tum.cit.aet.artemis.exam.service.supervision.formdown;

/**
 * One option of a choice field parsed from a Formdown field line.
 *
 * @param value the stored value of the option
 * @param label the label shown for the option
 */
public record FormdownOption(String value, String label) {
}
