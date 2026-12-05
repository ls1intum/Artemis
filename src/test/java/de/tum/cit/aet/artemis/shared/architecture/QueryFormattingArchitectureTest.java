package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaMethod;

/**
 * Keeps the queries of the repositories readable and reviewable.
 * <p>
 * A {@code @Query} is written as a text block, and the clauses that structure it start a line of their own: {@code WHERE},
 * {@code GROUP BY}, {@code ORDER BY}, {@code HAVING} and {@code UNION}. {@code SELECT ... FROM ... JOIN ...} may share a line, so a
 * short projection stays short. A query on one line cannot be reviewed clause by clause, and a change to it
 * shows up in a diff as the whole line.
 * <p>
 * The rules read the annotation values from the compiled classes. A string literal written as {@code "SELECT ..."} has no line break,
 * while every text block that follows the convention has at least one. Only clauses outside parentheses are checked, so a subquery or a
 * window function may stay on a single line.
 */
class QueryFormattingArchitectureTest extends AbstractArchitectureTest {

    /** A clause that has to begin its line. */
    private static final Pattern CLAUSE = Pattern.compile("\\b(WHERE|GROUP\\s+BY|ORDER\\s+BY|HAVING|UNION)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern STRING_LITERAL = Pattern.compile("'(?:[^']|'')*'");

    @Test
    void queriesAreTextBlocks() {
        List<String> violations = new ArrayList<>();
        forEachQuery((method, jpql) -> {
            if (jpql.indexOf('\n') < 0) {
                violations.add("%s: %s".formatted(method.getFullName(), jpql));
            }
        });

        assertThat(violations).as("""
                These @Query values are written on one line. Write every query as a text block, one clause per line, so that it can be \
                reviewed and changed line by line:

                @Query(\"\"\"
                        SELECT e
                        FROM Exercise e
                        WHERE e.id = :id
                        \"\"\")
                Queries:
                %s""".formatted(String.join("\n", violations))).isEmpty();
    }

    @Test
    void queryClausesStartTheirOwnLine() {
        List<String> violations = new ArrayList<>();
        forEachQuery((method, jpql) -> {
            if (jpql.indexOf('\n') < 0) {
                // reported by queriesAreTextBlocks
                return;
            }
            findClausesInsideLine(jpql).forEach(clause -> violations.add("%s: `%s`".formatted(method.getFullName(), clause)));
        });

        assertThat(violations).as("""
                These @Query values have a clause in the middle of a line. WHERE, GROUP BY, ORDER BY, HAVING and UNION start a line of \
                their own, outside parentheses:
                %s""".formatted(String.join("\n", violations))).isEmpty();
    }

    @Test
    void clauseDetectionHonoursLinesQuotesAndParentheses() {
        assertThat(findClausesInsideLine("SELECT e\nFROM Exercise e\nWHERE e.id = :id\n")).isEmpty();
        assertThat(findClausesInsideLine("SELECT e\nFROM Exercise e JOIN e.course c\n    LEFT JOIN e.team t\nWHERE e.id = :id\n    AND c.id = :courseId\nORDER BY e.id\n"))
                .isEmpty();
        assertThat(findClausesInsideLine("SELECT e\nFROM Exercise e WHERE e.id = :id\n")).containsExactly("FROM Exercise e WHERE");
        assertThat(findClausesInsideLine("SELECT e\nFROM Exercise e\nWHERE e.id = :id ORDER BY e.id\n")).containsExactly("WHERE e.id = :id ORDER BY");
        // inside parentheses, in a string literal and across a line break within parentheses
        assertThat(findClausesInsideLine("SELECT e\nFROM Exercise e\nWHERE e.id IN (SELECT x.id FROM X x WHERE x.a = 1)\n")).isEmpty();
        assertThat(findClausesInsideLine("SELECT e\nFROM Exercise e\nWHERE e.title = 'a WHERE b'\n")).isEmpty();
        assertThat(findClausesInsideLine("SELECT e\nFROM Exercise e\nWHERE e.id IN (\n    SELECT x.id FROM X x WHERE x.a = 1\n)\n")).isEmpty();
        // a clause after a subquery that was closed on the same line is outside the parentheses again
        assertThat(findClausesInsideLine("SELECT e\nFROM Exercise e\nWHERE e.id IN (SELECT 1) ORDER BY e.id\n")).containsExactly("WHERE e.id IN (SELECT 1) ORDER BY");
    }

    private void forEachQuery(QueryConsumer consumer) {
        productionClasses.stream().flatMap(javaClass -> javaClass.getMethods().stream())
                .forEach(method -> method.getAnnotations().stream().filter(annotation -> annotation.getRawType().isAssignableTo(Query.class))
                        .forEach(annotation -> queryValues(annotation).forEach(jpql -> consumer.accept(method, jpql))));
    }

    private static List<String> queryValues(JavaAnnotation<?> annotation) {
        List<String> values = new ArrayList<>();
        for (String attribute : List.of("value", "countQuery")) {
            annotation.get(attribute).filter(String.class::isInstance).map(String.class::cast).filter(value -> !value.isBlank()).ifPresent(values::add);
        }
        return values;
    }

    /**
     * Finds the clauses outside parentheses that do not begin their line.
     *
     * @param jpql the query
     * @return each offender as the text of its line from its first character to the clause
     */
    private static List<String> findClausesInsideLine(String jpql) {
        List<String> offenders = new ArrayList<>();
        int depth = 0;
        for (String line : jpql.split("\n")) {
            // Replace a string literal by blanks of the same length, so that the positions of the line stay valid.
            Matcher literals = STRING_LITERAL.matcher(line);
            String code = literals.replaceAll(match -> " ".repeat(match.group().length()));
            String trimmed = code.stripLeading();
            int indent = code.length() - trimmed.length();
            Matcher clause = CLAUSE.matcher(code);
            int scanned = 0;
            int lineDepth = depth;
            while (clause.find()) {
                lineDepth += parenthesisBalance(code, scanned, clause.start());
                scanned = clause.start();
                if (lineDepth == 0 && clause.start() > indent) {
                    offenders.add(code.substring(indent, clause.end()).replaceAll("\\s+", " "));
                }
            }
            depth += parenthesisBalance(code, 0, code.length());
            depth = Math.max(depth, 0);
        }
        return offenders;
    }

    private static int parenthesisBalance(String code, int from, int to) {
        int balance = 0;
        for (int i = from; i < to; i++) {
            char c = code.charAt(i);
            if (c == '(') {
                balance++;
            }
            else if (c == ')') {
                balance--;
            }
        }
        return balance;
    }

    @FunctionalInterface
    private interface QueryConsumer {

        void accept(JavaMethod method, String jpql);
    }
}
