package de.tum.cit.aet.artemis.exam.service.supervision.formdown;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One field of a Formdown step source.
 * <p>
 * The component order and the JSON property names mirror the shared conformance contract. Java cannot name a record
 * component {@code switch}, so the component is called {@code switchValue} and serialized as {@code switch}.
 *
 * @param name         the unique field name
 * @param type         one of the profile field types
 * @param label        the resolved label, the label source is not retained
 * @param required     whether the field is required
 * @param options      the options of a choice field, empty otherwise
 * @param min          the lower bound, a number or a date/time string
 * @param max          the upper bound, a number or a date/time string
 * @param step         the number step, {@code null} means one
 * @param minLength    the minimum text length
 * @param maxLength    the maximum text length
 * @param rows         the textarea rows
 * @param placeholder  the placeholder text
 * @param description  the help text
 * @param layout       the layout of a choice field
 * @param switchValue  whether a single checkbox is rendered as a switch
 * @param readonly     whether the field is readonly
 * @param defaultValue the validated default value
 * @param line         the 1-based source line
 */
public record FormdownField(String name, String type, String label, boolean required, List<FormdownOption> options, @Nullable Object min, @Nullable Object max,
        @Nullable Object step, @Nullable Integer minLength, @Nullable Integer maxLength, @Nullable Integer rows, @Nullable String placeholder, @Nullable String description,
        @Nullable String layout, @JsonProperty("switch") boolean switchValue, boolean readonly, @Nullable Object defaultValue, int line) {
}
