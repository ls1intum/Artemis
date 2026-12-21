package de.tum.cit.aet.artemis.core.config;

import java.util.Set;

import org.slf4j.Marker;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;

/**
 * These bidirectional lists store their position in the child row, as described in the database guideline.
 * Hibernate's suggested {@code @OrderBy} would sort on read and would no longer persist reordering.
 * Keep warnings for new associations visible so their mappings can be reviewed individually.
 */
public class HibernateOrderColumnLogFilter extends TurboFilter {

    private static final String WARNING = "HHH160246: Association 'de.tum.cit.aet.artemis.%s' is 'mappedBy' another entity and should not specify an '@OrderColumn' (use '@OrderBy' instead)";

    private static final Set<String> INTENTIONAL_MAPPINGS = Set.of(WARNING.formatted("exam.domain.Exam.exerciseGroups"),
            WARNING.formatted("iris.domain.message.IrisMessage.content"), WARNING.formatted("iris.domain.session.IrisSession.messages"),
            WARNING.formatted("quiz.domain.QuizExercise.quizQuestions"));

    @Override
    public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable throwable) {
        if (Level.WARN.equals(level) && "org.hibernate.orm.boot".equals(logger.getName()) && format != null && throwable == null && INTENTIONAL_MAPPINGS.contains(format)) {
            return FilterReply.DENY;
        }
        return FilterReply.NEUTRAL;
    }
}
