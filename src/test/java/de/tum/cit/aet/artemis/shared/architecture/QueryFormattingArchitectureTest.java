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
 * A {@code @Query} is written as a text block in the layout the server development guideline shows:
 * <ul>
 * <li>{@code SELECT}, {@code FROM}, {@code WHERE}, {@code GROUP BY}, {@code HAVING}, {@code ORDER BY}, {@code UNION} and {@code SET} start a
 * line of their own, at the left edge of the query;</li>
 * <li>every {@code JOIN} starts a line of its own, indented by four spaces, and so does every {@code AND} or {@code OR} that begins a line;</li>
 * <li>a line that continues a clause, such as the rest of a select list, is indented by at least four spaces.</li>
 * </ul>
 * A query on one line cannot be reviewed clause by clause, and a change to it shows up in a diff as the whole line.
 * <p>
 * The rules read the annotation values from the compiled classes. A string literal written as {@code "SELECT ..."} has no line break,
 * while every text block that follows the convention has at least one, and a text block loses the indentation that all of its lines share,
 * so the left edge of the query is column zero. Only what is outside parentheses is checked, so a subquery or a window function may stay
 * on a single line, and a line that begins with a closing parenthesis, as in {@code ), name AS (} between common table expressions, is exempt.
 */
class QueryFormattingArchitectureTest extends AbstractArchitectureTest {

    private static final int INDENT = 4;

    /**
     * A clause that starts a line at the left edge. {@code DELETE FROM} is one clause, and {@code DISTINCT FROM} is a comparison
     * rather than a clause.
     */
    private static final Pattern CLAUSE = Pattern
            .compile("(?<![:.\\w])\\b(SELECT|DELETE\\s+FROM|(?<!DELETE\\s)(?<!DISTINCT\\s)FROM|WHERE|GROUP\\s+BY|ORDER\\s+BY|HAVING|UNION|SET)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern JOIN = Pattern.compile("(?<![:.\\w])\\b(?:(?:LEFT|RIGHT|INNER|FULL|CROSS)\\s+)?(?:OUTER\\s+)?JOIN\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern LOGICAL_OPERATOR = Pattern.compile("^(AND|OR)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern LEADING_CLAUSE = Pattern.compile("^(?:UPDATE|INSERT|WITH|LIMIT|OFFSET)\\b|^" + CLAUSE.pattern(), Pattern.CASE_INSENSITIVE);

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
                            JOIN e.course c
                        WHERE e.id = :id
                            AND c.id = :courseId
                        \"\"\")
                Queries:
                %s""".formatted(String.join("\n", violations))).isEmpty();
    }

    @Test
    void queriesFollowTheClauseLayout() {
        List<String> violations = new ArrayList<>();
        forEachQuery((method, jpql) -> {
            if (jpql.indexOf('\n') < 0) {
                // reported by queriesAreTextBlocks
                return;
            }
            findLayoutViolations(jpql).forEach(violation -> violations.add("%s: %s".formatted(method.getFullName(), violation)));
        });

        assertThat(violations).as("""
                These @Query values do not follow the clause layout: SELECT, FROM, WHERE, GROUP BY, HAVING, ORDER BY, UNION and SET start a line \
                at the left edge, every JOIN, AND and OR that begins a line is indented by four spaces, and a line that continues a clause is \
                indented by at least four spaces. Anything inside parentheses is left alone.
                Violations:
                %s""".formatted(String.join("\n", violations))).isEmpty();
    }

    @Test
    void layoutDetectionHonoursLinesQuotesAndParentheses() {
        String well = "SELECT e\nFROM Exercise e\n    JOIN e.course c\n    LEFT JOIN e.team t\nWHERE e.id = :id\n    AND c.id = :courseId\n    OR t.id = 1\nORDER BY e.id\n";
        assertThat(findLayoutViolations(well)).isEmpty();
        assertThat(findLayoutViolations("SELECT e.id,\n    e.title\nFROM Exercise e\n")).isEmpty();
        assertThat(findLayoutViolations("DELETE FROM Exercise e\nWHERE e.id = :id\n")).isEmpty();
        assertThat(findLayoutViolations("SELECT 1\nFROM Exercise e\nWHERE e.a IS DISTINCT FROM e.b\n")).isEmpty();
        // a parameter or an attribute named like a keyword is not a clause
        assertThat(findLayoutViolations("SELECT e\nFROM Exercise e\nWHERE e.date >= :from AND e.set = :set AND e.from < :where\n")).isEmpty();

        assertThat(findLayoutViolations("SELECT e FROM Exercise e\n")).containsExactly("`SELECT e FROM` starts a clause in the middle of a line");
        assertThat(findLayoutViolations("SELECT e\nFROM Exercise e WHERE e.id = :id\n")).containsExactly("`FROM Exercise e WHERE` starts a clause in the middle of a line");
        assertThat(findLayoutViolations("SELECT e\nFROM Exercise e JOIN e.course c\n")).containsExactly("`FROM Exercise e JOIN` starts a join in the middle of a line");
        assertThat(findLayoutViolations("SELECT e\nFROM Exercise e\nJOIN e.course c\n")).containsExactly("`JOIN e.course c` is indented by 0 spaces, not 4");
        assertThat(findLayoutViolations("SELECT e\nFROM Exercise e\nWHERE e.id = :id\nAND e.a = 1\n")).containsExactly("`AND e.a = 1` is indented by 0 spaces, not 4");
        assertThat(findLayoutViolations("SELECT e\nFROM Exercise e\n    WHERE e.id = :id\n")).containsExactly("`WHERE e.id = :id` is indented by 4 spaces, not 0");
        assertThat(findLayoutViolations("SELECT e.id,\ne.title\nFROM Exercise e\n")).containsExactly("`e.title` continues a clause but is indented by 0 spaces, not at least 4");

        // inside parentheses, in a string literal and across a line break within parentheses
        assertThat(findLayoutViolations("SELECT e\nFROM Exercise e\nWHERE e.id IN (SELECT x.id FROM X x WHERE x.a = 1)\n")).isEmpty();
        assertThat(findLayoutViolations("SELECT e\nFROM Exercise e\nWHERE e.title = 'a WHERE b'\n")).isEmpty();
        assertThat(findLayoutViolations("SELECT e\nFROM Exercise e\nWHERE e.id IN (\nSELECT x.id FROM X x WHERE x.a = 1\n)\n")).isEmpty();
        assertThat(findLayoutViolations("WITH a AS (\nSELECT 1\n), b AS (\nSELECT 2\n)\nSELECT 3\nFROM a\n")).isEmpty();
        // a clause after a subquery that was closed on the same line is outside the parentheses again
        assertThat(findLayoutViolations("SELECT e\nFROM Exercise e\nWHERE e.id IN (SELECT 1) ORDER BY e.id\n"))
                .containsExactly("`WHERE e.id IN (SELECT 1) ORDER BY` starts a clause in the middle of a line");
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
     * Checks the layout of the part of a query that is outside parentheses.
     *
     * @param jpql the query
     * @return a description of every line that does not follow the layout
     */
    private static List<String> findLayoutViolations(String jpql) {
        List<String> violations = new ArrayList<>();
        int depth = 0;
        for (String line : jpql.split("\n")) {
            // Replace a string literal by blanks of the same length, so that the positions of the line stay valid.
            String code = STRING_LITERAL.matcher(line).replaceAll(match -> " ".repeat(match.group().length()));
            String text = code.stripLeading();
            int indent = code.length() - text.length();
            if (!text.isBlank() && depth == 0 && !text.startsWith(")")) {
                checkLineStart(line.stripLeading(), text, indent, violations);
                findMidLineClauses(code, indent, violations);
            }
            depth = Math.max(depth + parenthesisBalance(code, 0, code.length()), 0);
        }
        return violations;
    }

    private static void checkLineStart(String original, String text, int indent, List<String> violations) {
        if (JOIN.matcher(text).lookingAt()) {
            expectIndent(original, indent, INDENT, violations);
        }
        else if (LOGICAL_OPERATOR.matcher(text).find()) {
            expectIndent(original, indent, INDENT, violations);
        }
        else if (LEADING_CLAUSE.matcher(text).find()) {
            expectIndent(original, indent, 0, violations);
        }
        else if (indent < INDENT) {
            violations.add("`%s` continues a clause but is indented by %d spaces, not at least %d".formatted(original, indent, INDENT));
        }
    }

    private static void expectIndent(String original, int indent, int expected, List<String> violations) {
        if (indent != expected) {
            violations.add("`%s` is indented by %d spaces, not %d".formatted(original, indent, expected));
        }
    }

    /**
     * Finds the clauses and joins outside parentheses that do not begin their line.
     */
    private static void findMidLineClauses(String code, int indent, List<String> violations) {
        Matcher clause = CLAUSE.matcher(code);
        Matcher join = JOIN.matcher(code);
        while (clause.find()) {
            if (clause.start() > indent && isOutsideParentheses(code, clause.start())) {
                violations.add("`%s` starts a clause in the middle of a line".formatted(code.substring(indent, clause.end()).replaceAll("\\s+", " ")));
            }
        }
        while (join.find()) {
            if (join.start() > indent && isOutsideParentheses(code, join.start())) {
                violations.add("`%s` starts a join in the middle of a line".formatted(code.substring(indent, join.end()).replaceAll("\\s+", " ")));
            }
        }
    }

    /**
     * Tells whether a position of a line that starts outside parentheses is outside them as well.
     */
    private static boolean isOutsideParentheses(String code, int position) {
        return parenthesisBalance(code, 0, position) <= 0;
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
