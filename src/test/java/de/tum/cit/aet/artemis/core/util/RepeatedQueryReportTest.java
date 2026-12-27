package de.tum.cit.aet.artemis.core.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.servlet.HandlerMapping;

class RepeatedQueryReportTest {

    private final RepeatedQueryReport report = new RepeatedQueryReport();

    private final HibernateQueryInterceptor interceptor = new HibernateQueryInterceptor();

    @Test
    void keepsRequestsAndStatementsSeparateWithoutResettingTheTestBudget() throws Exception {
        interceptor.startQueryCount();
        for (int i = 0; i < 2; i++) {
            report.track(() -> {
                repeat("select id from post where id=?", 4);
                repeat("select title from post where id=?", 4);
                repeat("update post set title=?", 6);
                return messages();
            });
        }
        assertThat(interceptor.getQueryCount()).isEqualTo(28);
        assertThat(interceptor.getStatements()).hasSize(28);
        assertThat(report.finish()).isEmpty();
    }

    @Test
    void reportsThePeakPerRouteAndTableWithoutPrintingSqlOrRequestValues() throws Exception {
        for (int count : new int[] { 2, 100, 5 }) {
            report.track(() -> {
                repeat("select id from saved_post where post_type='private'", count);
                repeat("select id from jhi_user where login=?", 5);
                return messages();
            });
        }
        assertThat(report.finish()).containsSubsequence("100x GET /messages/{id} [saved_post]", "RepeatedQueryReportTest.", "5x GET /messages/{id} [jhi_user]")
                .doesNotContain("private", "123", "login").containsOnlyOnce("saved_post");
        assertThat(report.finish()).isEmpty();
    }

    private void repeat(String sql, int count) {
        for (int i = 0; i < count; i++) {
            interceptor.inspect(sql);
        }
    }

    private static ResultActions messages() {
        var request = new MockHttpServletRequest("GET", "/messages/123");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/messages/{id}");
        var result = mock(MvcResult.class);
        when(result.getRequest()).thenReturn(request);
        var actions = mock(ResultActions.class);
        when(actions.andReturn()).thenReturn(result);
        return actions;
    }
}
