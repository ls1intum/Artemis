package de.tum.cit.aet.artemis.iris.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardCourseSessionsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyCostDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyMessagesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyRatingsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailyResponsesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardDailySessionsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardMessageStatsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardModeResponsesDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardModeSessionsDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisDashboardResponseCountsDTO;

/**
 * Native queries behind the Iris admin dashboard.
 * <p>
 * The dashboard queries take an {@code aiSelection} parameter (see {@link de.tum.cit.aet.artemis.iris.config.IrisDashboardAiSelection#queryValue()}). With
 * {@code 'ALL'} they apply no filter. Otherwise they keep only rows whose user (the session's user, or the token usage
 * trace's user) currently has that AI selection in {@code user_ai_preference}.
 */
@Repository
@Lazy
@Conditional(IrisEnabled.class)
public interface IrisAdminDashboardRepository extends ArtemisJpaRepository<IrisMessage, Long> {

    @Query(nativeQuery = true, value = """
            SELECT COUNT(*)
            FROM iris_session s
            WHERE s.creation_date >= :from AND s.creation_date < :to
                AND s.discriminator IN ('CHAT', 'TUTOR_SUGGESTION')
                AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = s.user_id AND p.selection_decision = :aiSelection))
            """)
    long countTotalSessions(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    // A reply may be outside the window. Context, command and summary markers and intermediate LLM
    // output are never answers. Message ids break ties when timestamps coincide.
    String UNANSWERED_COUNT = """
                COUNT(CASE WHEN NOT EXISTS (
                    SELECT 1 FROM iris_message reply
                    WHERE reply.session_id = u.session_id
                        AND reply.sender NOT IN ('USER', 'CTXSWAP', 'COMMAND', 'SUMMARY')
                        AND NOT (reply.sender = 'LLM' AND COALESCE(reply.intermediate, FALSE))
                        AND (reply.sent_at > u.sent_at OR (reply.sent_at = u.sent_at AND reply.id > u.id))
                ) THEN 1 END)
            """;

    String USER_MESSAGES = """
            FROM iris_message u
                JOIN iris_session s ON s.id = u.session_id
            WHERE u.sender = 'USER' AND u.sent_at >= :from AND u.sent_at < :to
                AND s.discriminator IN ('CHAT', 'TUTOR_SUGGESTION')
                AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = s.user_id AND p.selection_decision = :aiSelection))
            """;

    /**
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param aiSelection current user selection, or ALL
     * @return message volume, active users, engagement and feedback in one scan
     */
    @Query(nativeQuery = true, value = """
            SELECT COUNT(*),
                COUNT(DISTINCT CASE WHEN m.sender = 'USER' THEN s.user_id END),
                COUNT(DISTINCT CASE WHEN m.sender = 'USER' AND s.creation_date >= :from AND s.creation_date < :to THEN s.id END),
                COUNT(CASE WHEN m.sender = 'LLM' AND NOT COALESCE(m.intermediate, FALSE) THEN 1 END),
                COUNT(CASE WHEN m.sender = 'LLM' AND NOT COALESCE(m.intermediate, FALSE) AND m.helpful = TRUE THEN 1 END),
                COUNT(CASE WHEN m.sender = 'LLM' AND NOT COALESCE(m.intermediate, FALSE) AND m.helpful = FALSE THEN 1 END),
                COUNT(DISTINCT CASE WHEN m.sender = 'LLM' AND NOT COALESCE(m.intermediate, FALSE) AND m.helpful = TRUE
                    AND s.creation_date >= :from AND s.creation_date < :to THEN s.id END),
                COUNT(DISTINCT CASE WHEN m.sender = 'LLM' AND NOT COALESCE(m.intermediate, FALSE) AND m.helpful = FALSE
                    AND s.creation_date >= :from AND s.creation_date < :to THEN s.id END)
            FROM iris_message m
                JOIN iris_session s ON s.id = m.session_id
            WHERE m.sent_at >= :from AND m.sent_at < :to
                AND s.discriminator IN ('CHAT', 'TUTOR_SUGGESTION')
                AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = s.user_id AND p.selection_decision = :aiSelection))
            """)
    IrisDashboardMessageStatsDTO findMessageStats(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    /**
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param aiSelection current user selection, or ALL
     * @return response counts for the overview and alert, including sessions started before the window
     */
    @Query(nativeQuery = true, value = """
            SELECT COALESCE(SUM(totals.messages), 0), COUNT(*), COALESCE(SUM(totals.unanswered), 0),
                COUNT(CASE WHEN totals.unanswered > 0 THEN 1 END)
            FROM (
                SELECT COUNT(*) AS messages,
                """ + UNANSWERED_COUNT + """
                AS unanswered
            """ + USER_MESSAGES + """
                GROUP BY u.session_id
            ) totals
            """)
    IrisDashboardResponseCountsDTO findResponseCounts(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    /**
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param aiSelection current user selection, or ALL
     * @return user timestamps and the time of the next message only when it is a final LLM answer
     */
    @Query(nativeQuery = true, value = """
            SELECT u.sent_at,
                (SELECT CASE WHEN m.sender = 'LLM' THEN m.sent_at END
                 FROM iris_message m
                 WHERE m.session_id = u.session_id
                     AND (m.sent_at > u.sent_at OR (m.sent_at = u.sent_at AND m.id > u.id))
                     AND m.sender NOT IN ('CTXSWAP', 'COMMAND', 'SUMMARY')
                     AND NOT (m.sender = 'LLM' AND COALESCE(m.intermediate, FALSE))
                 ORDER BY m.sent_at, m.id LIMIT 1)
            """ + USER_MESSAGES)
    List<Object[]> findResponseTimes(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    @Query(nativeQuery = true, value = """
            SELECT CASE WHEN t.iris_message_id IS NOT NULL THEN 1 ELSE 0 END AS chatAttributed,
                   COALESCE(SUM(r.total_cost_usd), 0.0) AS totalCostUsd,
                   SUM(CASE WHEN r.total_cost_usd IS NULL THEN 1 ELSE 0 END) AS unpricedRequests
            FROM llm_token_usage_trace t
                JOIN llm_token_usage_request r ON r.trace_id = t.id
            WHERE t.service = 'IRIS'
                AND t.time >= :from AND t.time < :to
                AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = t.user_id AND p.selection_decision = :aiSelection))
            GROUP BY CASE WHEN t.iris_message_id IS NOT NULL THEN 1 ELSE 0 END
            """)
    List<Object[]> computeTokenCost(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    /**
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param aiSelection current user selection, or ALL
     * @return session totals and activity grouped by the day of session creation
     */
    @Query(nativeQuery = true, value = """
            SELECT CAST(s.creation_date AS DATE), COUNT(*),
                COUNT(CASE WHEN EXISTS (
                    SELECT 1 FROM iris_message m
                    WHERE m.session_id = s.id AND m.sender = 'USER' AND m.sent_at >= :from AND m.sent_at < :to
                ) THEN 1 END)
            FROM iris_session s
            WHERE s.creation_date >= :from AND s.creation_date < :to
                AND s.discriminator IN ('CHAT', 'TUTOR_SUGGESTION')
                AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = s.user_id AND p.selection_decision = :aiSelection))
            GROUP BY CAST(s.creation_date AS DATE)
            """)
    List<IrisDashboardDailySessionsDTO> findDailySessions(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    /**
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param aiSelection current user selection, or ALL
     * @return user and LLM message totals per day
     */
    @Query(nativeQuery = true, value = """
            SELECT CAST(m.sent_at AS DATE),
                COUNT(CASE WHEN m.sender = 'USER' THEN 1 END), COUNT(CASE WHEN m.sender = 'LLM' THEN 1 END)
            FROM iris_message m
                JOIN iris_session s ON s.id = m.session_id
            WHERE m.sent_at >= :from AND m.sent_at < :to
                AND s.discriminator IN ('CHAT', 'TUTOR_SUGGESTION')
                AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = s.user_id AND p.selection_decision = :aiSelection))
                AND m.sender IN ('USER', 'LLM')
            GROUP BY CAST(m.sent_at AS DATE)
            """)
    List<IrisDashboardDailyMessagesDTO> findDailyMessages(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    /**
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param aiSelection current user selection, or ALL
     * @return final LLM message ratings per day
     */
    @Query(nativeQuery = true, value = """
            SELECT CAST(m.sent_at AS DATE), COUNT(CASE WHEN m.helpful = TRUE THEN 1 END),
                COUNT(CASE WHEN m.helpful = FALSE THEN 1 END), COUNT(*)
            FROM iris_message m
                JOIN iris_session s ON s.id = m.session_id
            WHERE m.sent_at >= :from AND m.sent_at < :to
                AND s.discriminator IN ('CHAT', 'TUTOR_SUGGESTION')
                AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = s.user_id AND p.selection_decision = :aiSelection))
                AND m.sender = 'LLM' AND NOT COALESCE(m.intermediate, FALSE)
            GROUP BY CAST(m.sent_at AS DATE)
            """)
    List<IrisDashboardDailyRatingsDTO> findDailyRatings(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    /**
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param aiSelection current user selection, or ALL
     * @return provider costs per UTC day for chat and other Iris requests
     */
    @Query(nativeQuery = true, value = """
            SELECT CAST(t.time AS DATE),
                COALESCE(SUM(CASE WHEN t.iris_message_id IS NOT NULL THEN r.total_cost_usd END), 0.0),
                COALESCE(SUM(CASE WHEN t.iris_message_id IS NULL THEN r.total_cost_usd END), 0.0),
                COUNT(CASE WHEN r.total_cost_usd IS NULL THEN 1 END)
            FROM llm_token_usage_trace t
                JOIN llm_token_usage_request r ON r.trace_id = t.id
            WHERE t.service = 'IRIS'
                AND t.time >= :from AND t.time < :to
                AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = t.user_id AND p.selection_decision = :aiSelection))
            GROUP BY CAST(t.time AS DATE)
            """)
    List<IrisDashboardDailyCostDTO> findDailyCost(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    /**
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param aiSelection current user selection, or ALL
     * @return eligible and unanswered messages per day
     */
    @Query(nativeQuery = true, value = """
            SELECT CAST(u.sent_at AS DATE), COUNT(*),
            """ + UNANSWERED_COUNT + USER_MESSAGES + """
            GROUP BY CAST(u.sent_at AS DATE)
            """)
    List<IrisDashboardDailyResponsesDTO> findDailyResponses(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    /**
     * @param from            start of the window (inclusive)
     * @param to              end of the window (exclusive)
     * @param aiSelection     current user selection, or ALL
     * @param includeActivity whether to check for user messages, which the digest skips
     * @return session counts per mode, with zero active sessions when activity was not requested
     */
    @Query(nativeQuery = true, value = """
            SELECT CASE WHEN s.discriminator = 'TUTOR_SUGGESTION' THEN 'TUTOR_SUGGESTION' ELSE COALESCE(s.chat_mode, 'UNKNOWN') END AS modeLabel, COUNT(*),
                COUNT(CASE WHEN :includeActivity = TRUE AND EXISTS (
                    SELECT 1 FROM iris_message m
                    WHERE m.session_id = s.id AND m.sender = 'USER' AND m.sent_at >= :from AND m.sent_at < :to
                ) THEN 1 END)
            FROM iris_session s
            WHERE s.creation_date >= :from AND s.creation_date < :to
                AND s.discriminator IN ('CHAT', 'TUTOR_SUGGESTION')
                AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = s.user_id AND p.selection_decision = :aiSelection))
            GROUP BY modeLabel
            """)
    List<IrisDashboardModeSessionsDTO> findSessionsByMode(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection,
            @Param("includeActivity") boolean includeActivity);

    /**
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param aiSelection current user selection, or ALL
     * @return eligible and unanswered messages per mode
     */
    @Query(nativeQuery = true, value = """
            SELECT CASE WHEN s.discriminator = 'TUTOR_SUGGESTION' THEN 'TUTOR_SUGGESTION' ELSE COALESCE(s.chat_mode, 'UNKNOWN') END AS modeLabel, COUNT(*),
            """ + UNANSWERED_COUNT + USER_MESSAGES + """
            GROUP BY modeLabel
            """)
    List<IrisDashboardModeResponsesDTO> findResponsesByMode(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);

    /**
     * @param from        start of the window (inclusive)
     * @param to          end of the window (exclusive)
     * @param aiSelection current user selection, or ALL
     * @param limit       maximum number of courses
     * @return top courses ranked before resolving titles so the join touches only the selected courses
     */
    @Query(nativeQuery = true, value = """
            SELECT ranked.course_id, ranked.sessionCount, c.title
            FROM (
                SELECT s.course_id, COUNT(*) AS sessionCount
                FROM iris_session s
                WHERE s.creation_date >= :from AND s.creation_date < :to
                    AND s.discriminator = 'CHAT' AND s.course_id IS NOT NULL
                    AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = s.user_id AND p.selection_decision = :aiSelection))
                GROUP BY s.course_id
                ORDER BY sessionCount DESC, s.course_id
                LIMIT :limit
            ) ranked
                LEFT JOIN course c ON c.id = ranked.course_id
            ORDER BY ranked.sessionCount DESC, ranked.course_id
            """)
    List<IrisDashboardCourseSessionsDTO> findTopCoursesBySessionCount(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection,
            @Param("limit") int limit);

    @Query(nativeQuery = true, value = """
            SELECT r.model,
                   SUM(r.num_input_tokens + r.num_output_tokens) AS totalTokens,
                   COALESCE(SUM(r.total_cost_usd), 0.0) AS totalCostUsd,
                   SUM(CASE WHEN r.total_cost_usd IS NULL THEN 1 ELSE 0 END) AS unpricedRequests
            FROM llm_token_usage_trace t
                JOIN llm_token_usage_request r ON r.trace_id = t.id
            WHERE t.service = 'IRIS'
                AND t.time >= :from AND t.time < :to
                AND (:aiSelection = 'ALL' OR EXISTS (SELECT 1 FROM user_ai_preference p WHERE p.user_id = t.user_id AND p.selection_decision = :aiSelection))
            GROUP BY r.model
            """)
    List<Object[]> computeTokenCostByModel(@Param("from") Instant from, @Param("to") Instant to, @Param("aiSelection") String aiSelection);
}
