package de.tum.cit.aet.artemis.exam.service.supervision.formdown;

import java.util.List;

/**
 * The result of parsing a Formdown step source.
 *
 * @param fields      the fields that could be parsed, in source order
 * @param diagnostics the problems found, in document order
 */
public record FormdownParseResult(List<FormdownField> fields, List<FormdownDiagnostic> diagnostics) {
}
