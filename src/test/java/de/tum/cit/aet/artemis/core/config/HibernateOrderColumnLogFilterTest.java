package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.core.spi.FilterReply;

class HibernateOrderColumnLogFilterTest {

    private final HibernateOrderColumnLogFilter filter = new HibernateOrderColumnLogFilter();

    private final Logger boot = (Logger) LoggerFactory.getLogger("org.hibernate.orm.boot");

    private static String warning(String association) {
        return "HHH160246: Association 'de.tum.cit.aet.artemis." + association + "' is 'mappedBy' another entity and should not specify an '@OrderColumn' (use '@OrderBy' instead)";
    }

    @ParameterizedTest
    @ValueSource(strings = { "exam.domain.Exam.exerciseGroups", "iris.domain.message.IrisMessage.content", "iris.domain.session.IrisSession.messages",
            "quiz.domain.QuizExercise.quizQuestions" })
    void filtersReviewedMappings(String association) {
        assertThat(filter.decide(null, boot, Level.WARN, warning(association), null, null)).isEqualTo(FilterReply.DENY);
    }

    @Test
    void leavesNewAssociationsOtherDiagnosticsAndErrorsVisible() {
        String known = warning("exam.domain.Exam.exerciseGroups");
        assertThat(filter.decide(null, boot, Level.WARN, warning("exam.domain.Exam.rooms"), null, null)).isEqualTo(FilterReply.NEUTRAL);
        assertThat(filter.decide(null, boot, Level.WARN, "Another mapping warning", null, null)).isEqualTo(FilterReply.NEUTRAL);
        assertThat(filter.decide(null, boot, Level.ERROR, known, null, null)).isEqualTo(FilterReply.NEUTRAL);
        assertThat(filter.decide(null, boot, Level.WARN, known, null, new IllegalStateException())).isEqualTo(FilterReply.NEUTRAL);
        assertThat(filter.decide(null, (Logger) LoggerFactory.getLogger("org.hibernate"), Level.WARN, known, null, null)).isEqualTo(FilterReply.NEUTRAL);
    }
}
