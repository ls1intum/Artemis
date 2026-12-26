package de.tum.cit.aet.artemis.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.admin.domain.FeatureUsageStatus;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageAreaSummaryDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageDigestDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageFeatureChangeDTO;
import de.tum.cit.aet.artemis.admin.dto.FeatureUsageOverviewDTO;
import de.tum.cit.aet.artemis.admin.dto.UserFeatureUsageDTO;
import de.tum.cit.aet.artemis.core.service.featureusage.ProductArea;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;

/**
 * Tests the roll-up behind the weekly email.
 * <p>
 * The digest is built from the same report the admin page shows, so the risk is not in the numbers themselves but in the
 * aggregation: automatic calls must not make an area look used, an area nobody used must not be crowded out of the table
 * by busier ones, and an area this deployment does not offer must not appear at all.
 */
class FeatureUsageDigestServiceTest {

    private static final LocalDate FROM = LocalDate.now(ZoneOffset.UTC).minusDays(6);

    private FeatureUsageQueryService queryService;

    private FeatureUsageDigestService service;

    @BeforeEach
    void init() {
        queryService = mock(FeatureUsageQueryService.class);
        service = new FeatureUsageDigestService(queryService);
    }

    @Test
    void shouldRollUpUseAndFeatureCountsPerArea() {
        givenOverview(Map.of(UserFeature.PROGRAMMING_ONLINE_EDITOR, used(100, 50, 5), UserFeature.PROGRAMMING_RESULTS, used(0, 30, 1), UserFeature.PROGRAMMING_ONLINE_IDE, unused(),
                UserFeature.PROGRAMMING_REPOSITORY_HISTORY, onlyAutomatic(400)));

        FeatureUsageAreaSummaryDTO programming = areaOf(service.buildWeeklyDigest(), ProductArea.PROGRAMMING);

        // actions and views only, the 400 automatic calls are not use
        assertThat(programming.useCount()).isEqualTo(180);
        assertThat(programming.usedFeatures()).isEqualTo(2);
        assertThat(programming.availableFeatures()).isEqualTo(4);
    }

    @Test
    void shouldCountFeaturesThatOnlyReceivedAutomaticCallsAsUnused() {
        givenOverview(Map.of(UserFeature.HYPERION_VARIANT_GENERATION, onlyAutomatic(700), UserFeature.HYPERION_CODE_GENERATION, unused(), UserFeature.FAQ, used(0, 3, 0)));

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        assertThat(digest.useCount()).isEqualTo(3);
        assertThat(digest.usedFeatures()).isEqualTo(1);
        assertThat(digest.unusedFeatures()).isEqualTo(2);
        // an area that only saw automatic calls was not used, and is listed so that it cannot be overlooked
        assertThat(areaOf(digest, ProductArea.AI_AUTHORING).usedFeatures()).isZero();
    }

    @Test
    void shouldOrderAreasByUse() {
        givenOverview(Map.of(UserFeature.QUIZ_LIVE, used(5, 0, 0), UserFeature.PROGRAMMING_ONLINE_EDITOR, used(100, 0, 0), UserFeature.FAQ, used(0, 20, 0)));

        assertThat(service.buildWeeklyDigest().areas()).extracting(FeatureUsageAreaSummaryDTO::area).containsExactly(ProductArea.PROGRAMMING, ProductArea.COMMUNICATION,
                ProductArea.QUIZ);
    }

    @Test
    void shouldLeaveOutAreasThisDeploymentDoesNotOffer() {
        // every other feature is not available, so their areas must not appear
        givenOverview(Map.of(UserFeature.QUIZ_LIVE, used(5, 0, 0), UserFeature.DEIMOS, unused()));

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        assertThat(digest.areas()).extracting(FeatureUsageAreaSummaryDTO::area).containsExactlyInAnyOrder(ProductArea.QUIZ, ProductArea.INTEGRITY);
        assertThat(digest.availableFeatures()).isEqualTo(2);
    }

    /**
     * Twenty areas cannot all be a row in an email. The busiest ones are, but an area nobody used must not be crowded out by
     * them, because that is what the reader is looking for.
     */
    @Test
    void shouldKeepAnAreaNobodyUsedOnTheListAndCountTheOnesLeftOut() {
        Map<UserFeature, Usage> usage = new EnumMap<>(UserFeature.class);
        int rank = 0;
        for (ProductArea area : ProductArea.values()) {
            UserFeature first = Arrays.stream(UserFeature.values()).filter(feature -> feature.getArea() == area).findFirst().orElseThrow();
            usage.put(first, area == ProductArea.QUIZ ? unused() : used(1000 - 10L * rank++, 0, 0));
        }
        givenOverview(usage);

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        assertThat(digest.areas()).hasSize(FeatureUsageDigestService.MAX_AREAS);
        assertThat(digest.areas()).extracting(FeatureUsageAreaSummaryDTO::area).contains(ProductArea.QUIZ);
        assertThat(digest.moreAreas()).isEqualTo(ProductArea.values().length - FeatureUsageDigestService.MAX_AREAS);
        // busiest first, the idle area last
        assertThat(digest.areas().getLast().area()).isEqualTo(ProductArea.QUIZ);
    }

    @Test
    void shouldKeepTheIdleAreasThatWereUsedBeforeWhenThereAreMoreThanFit() {
        Map<UserFeature, Usage> usage = new EnumMap<>(UserFeature.class);
        usage.put(firstFeatureOf(ProductArea.PROGRAMMING), used(1000, 0, 0));
        // never used, used a little before, and used a lot before: only the last two fit
        usage.put(firstFeatureOf(ProductArea.EXAMS), unused());
        usage.put(firstFeatureOf(ProductArea.QUIZ), unused().after(5));
        usage.put(firstFeatureOf(ProductArea.LECTURES), unused().after(900));
        givenOverview(usage);

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        assertThat(digest.areas()).extracting(FeatureUsageAreaSummaryDTO::area).containsExactly(ProductArea.PROGRAMMING, ProductArea.LECTURES, ProductArea.QUIZ);
        assertThat(digest.moreAreas()).isEqualTo(1);
    }

    @Test
    void shouldApplyTheChangeThresholdBeforeRounding() {
        // 219 against 200 is 9.5 percent, which displays as 10 but is below the threshold; 220 against 200 is exactly 10
        givenOverview(Map.of(UserFeature.PROGRAMMING_ONLINE_EDITOR, used(219, 0, 0).after(200), UserFeature.QUIZ_LIVE, used(220, 0, 0).after(200)));

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        assertThat(digest.risers()).extracting(FeatureUsageFeatureChangeDTO::feature).containsExactly(UserFeature.QUIZ_LIVE);
    }

    @Test
    void shouldCompareEachAreaAgainstTheWindowBefore() {
        givenOverview(Map.of(UserFeature.PROGRAMMING_ONLINE_EDITOR, used(150, 0, 0).after(80), UserFeature.PROGRAMMING_RESULTS, used(0, 0, 0).after(20)));

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        FeatureUsageAreaSummaryDTO programming = areaOf(digest, ProductArea.PROGRAMMING);
        assertThat(programming.useCount()).isEqualTo(150);
        assertThat(programming.previousUseCount()).isEqualTo(100);
        assertThat(programming.changePercent()).isEqualTo(50);
        assertThat(digest.previousUseCount()).isEqualTo(100);
        assertThat(digest.useChangePercent()).isEqualTo(50);
    }

    /**
     * An area that is not offered any more but was used in the previous week is not a row of the table, because it has nothing
     * to show now, but it is counted among the areas the mail leaves out, and the headline still includes its earlier use.
     */
    @Test
    void shouldReportAnAreaThatWasUsedLastWeekAndIsNoLongerOffered() {
        givenOverview(Map.of(UserFeature.QUIZ_LIVE, used(5, 0, 0), UserFeature.SCIENCE, Usage.NOT_AVAILABLE.after(40)));

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        assertThat(digest.areas()).extracting(FeatureUsageAreaSummaryDTO::area).doesNotContain(ProductArea.COMPETENCIES);
        assertThat(digest.moreAreas()).isEqualTo(1);
        assertThat(digest.previousUseCount()).isEqualTo(40);
        assertThat(digest.useCount()).isEqualTo(5);
    }

    @Test
    void shouldRankRisersAndFallersByTheAbsoluteChangeAndIgnoreSmallOnes() {
        givenOverview(Map.of(UserFeature.PROGRAMMING_ONLINE_EDITOR, used(900, 0, 0).after(500), UserFeature.QUIZ_LIVE, used(40, 0, 0).after(0), UserFeature.PROGRAMMING_RESULTS,
                used(300, 0, 0).after(450), UserFeature.FAQ, used(10, 0, 0).after(10), UserFeature.COURSE_DASHBOARD, used(100, 0, 0).after(98),
                UserFeature.PROGRAMMING_REPOSITORY_HISTORY, used(8, 0, 0).after(4)));

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        // 400 beats 40, whatever the percentages say. 2 more on top of 98 is no change, and 4 to 8 uses is no trend.
        assertThat(digest.risers()).extracting(FeatureUsageFeatureChangeDTO::feature).containsExactly(UserFeature.PROGRAMMING_ONLINE_EDITOR, UserFeature.QUIZ_LIVE);
        assertThat(digest.fallers()).extracting(FeatureUsageFeatureChangeDTO::feature).containsExactly(UserFeature.PROGRAMMING_RESULTS);
        // a feature that was not used before has nothing to compare against
        assertThat(digest.risers().get(1).changePercent()).isNull();
        assertThat(digest.fallers().getFirst().changePercent()).isEqualTo(-33);
    }

    @Test
    void shouldReportAFeatureThatWasUsedBeforeAndNotAtAllAsStoppedAndNotAsDeclining() {
        givenOverview(Map.of(UserFeature.EXAM_TAKE, unused().after(120), UserFeature.QUIZ_TRAINING, unused().after(3), UserFeature.QUIZ_LIVE, used(5, 0, 0)));

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        // three earlier uses are not a feature people relied on, so it is named among the unused ones instead
        assertThat(digest.stopped()).extracting(FeatureUsageFeatureChangeDTO::feature).containsExactly(UserFeature.EXAM_TAKE);
        assertThat(digest.stopped().getFirst().previousUseCount()).isEqualTo(120);
        assertThat(digest.fallers()).isEmpty();
        // each is named once: the stopped one in its own list, the other among the features nobody used
        assertThat(digest.unusedFeatures()).isEqualTo(2);
        assertThat(digest.neverUsedFeatureList()).containsExactly(UserFeature.QUIZ_TRAINING);
    }

    @Test
    void shouldListTheFeaturesNobodyUsedInCatalogueOrder() {
        givenOverview(Map.of(UserFeature.QUIZ_LIVE, used(5, 0, 0), UserFeature.QUIZ_TRAINING, unused(), UserFeature.COURSE_DASHBOARD, onlyAutomatic(30), UserFeature.DEIMOS,
                Usage.NOT_AVAILABLE));

        // the automatic-only feature counts as unused, and the one this deployment does not offer is not listed at all
        assertThat(service.buildWeeklyDigest().neverUsedFeatureList()).containsExactly(UserFeature.COURSE_DASHBOARD, UserFeature.QUIZ_TRAINING);
    }

    @Test
    void shouldCutTheListOfUnusedFeaturesOffButKeepTheCount() {
        Map<UserFeature, Usage> usage = Arrays.stream(UserFeature.values()).collect(Collectors.toMap(Function.identity(), feature -> unused()));

        givenOverview(usage);
        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        assertThat(digest.neverUsedFeatureList()).hasSize(FeatureUsageDigestService.MAX_UNUSED_FEATURES_LISTED);
        assertThat(digest.neverUsedFeatures()).isEqualTo(UserFeature.values().length);
        assertThat(digest.unusedFeatures()).isEqualTo(UserFeature.values().length);
    }

    @Test
    void shouldReportNoChangeWhenThereIsNothingToCompareAgainst() {
        givenOverview(Map.of(UserFeature.PROGRAMMING_ONLINE_EDITOR, used(10, 0, 0)));

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        assertThat(areaOf(digest, ProductArea.PROGRAMMING).changePercent()).isNull();
        assertThat(digest.useChangePercent()).isNull();
    }

    @Test
    void shouldReportADrop() {
        givenOverview(Map.of(UserFeature.PROGRAMMING_ONLINE_EDITOR, used(25, 0, 0).after(100)));

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        assertThat(areaOf(digest, ProductArea.PROGRAMMING).changePercent()).isEqualTo(-75);
        assertThat(digest.useChangePercent()).isEqualTo(-75);
    }

    @Test
    void shouldCompareTheNumberOfUsedFeatures() {
        givenOverview(Map.of(UserFeature.PROGRAMMING_ONLINE_EDITOR, used(25, 0, 0).after(100), UserFeature.QUIZ_LIVE, used(5, 0, 0).after(0), UserFeature.FAQ,
                used(5, 0, 0).after(0), UserFeature.EXAM_TAKE, unused().after(10)));

        assertThat(service.buildWeeklyDigest().usedFeaturesDifference()).isEqualTo(1);
    }

    @Test
    void shouldBeEmptyWhenNothingWasUsed() {
        givenOverview(Map.of(UserFeature.HYPERION_VARIANT_GENERATION, onlyAutomatic(50), UserFeature.DEIMOS, unused()));

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        // automatic calls alone must not make the digest look like a week of use
        assertThat(digest.isEmpty()).isTrue();
    }

    @Test
    void shouldCoverExactlyOneWeek() {
        givenOverview(Map.of());

        FeatureUsageDigestDTO digest = service.buildWeeklyDigest();

        verify(queryService).getOverview(eq(FeatureUsageDigestService.DIGEST_WINDOW_IN_DAYS), eq(null));
        assertThat(digest.days()).isEqualTo(7);
        assertThat(digest.from()).isEqualTo(FROM);
        assertThat(digest.to()).isEqualTo(LocalDate.now(ZoneOffset.UTC));
    }

    private static FeatureUsageAreaSummaryDTO areaOf(FeatureUsageDigestDTO digest, ProductArea area) {
        return digest.areas().stream().filter(summary -> summary.area() == area).findFirst().orElseThrow();
    }

    @Test
    void shouldNotCompareWhenTheWindowBeforeWasNotRecordedInFull() {
        Map<UserFeature, Usage> usage = new EnumMap<>(UserFeature.class);
        usage.put(UserFeature.PROGRAMMING_ONLINE_EDITOR, used(900, 0, 0).after(500));
        usage.put(UserFeature.QUIZ_LIVE, used(40, 0, 0).after(0));
        usage.put(UserFeature.EXAM_TAKE, unused().after(120));
        // recording began inside the window before: every figure from it is an artefact of the missing days
        givenOverview(usage, FROM.minusDays(3).atStartOfDay(ZoneOffset.UTC).toInstant());

        var digest = service.buildWeeklyDigest();

        assertThat(digest.comparable()).isFalse();
        assertThat(digest.previousUseCount()).isZero();
        assertThat(digest.useChangePercent()).isNull();
        assertThat(digest.usedFeaturesDifference()).isZero();
        assertThat(digest.risers()).isEmpty();
        assertThat(digest.fallers()).isEmpty();
        assertThat(digest.stopped()).isEmpty();
        assertThat(digest.areas()).allSatisfy(area -> assertThat(area.previousUseCount()).isZero());
        // what was used before is still not used now, so it is listed with the others instead of being lost
        assertThat(digest.neverUsedFeatureList()).contains(UserFeature.EXAM_TAKE);
    }

    /**
     * Stubs the report the digest is built from. Every catalogue feature that is not listed is reported as not available,
     * which is what an overview of a deployment with only these features switched on looks like.
     */
    private void givenOverview(Map<UserFeature, Usage> usage) {
        givenOverview(usage, FROM.minusDays(30).atStartOfDay(ZoneOffset.UTC).toInstant());
    }

    private void givenOverview(Map<UserFeature, Usage> usage, Instant recordingSince) {
        Map<UserFeature, UserFeatureUsageDTO> features = Arrays.stream(UserFeature.values())
                .collect(Collectors.toMap(Function.identity(), feature -> usage.getOrDefault(feature, Usage.NOT_AVAILABLE).toDTO(feature)));
        List<UserFeatureUsageDTO> list = Arrays.stream(UserFeature.values()).map(features::get).toList();
        long available = list.stream().filter(feature -> feature.status() != FeatureUsageStatus.NOT_AVAILABLE).count();
        long used = list.stream().filter(feature -> feature.status() == FeatureUsageStatus.USED).count();
        long onlyAutomatic = list.stream().filter(feature -> feature.status() == FeatureUsageStatus.ONLY_AUTOMATIC).count();
        long unused = list.stream().filter(feature -> feature.status() == FeatureUsageStatus.UNUSED).count();
        long actions = list.stream().mapToLong(UserFeatureUsageDTO::actionCount).sum();
        long views = list.stream().mapToLong(UserFeatureUsageDTO::viewCount).sum();
        long previousUse = list.stream().mapToLong(UserFeatureUsageDTO::previousUseCount).sum();
        long previousUsed = list.stream().filter(feature -> feature.status() != FeatureUsageStatus.NOT_AVAILABLE && feature.previousUseCount() > 0).count();
        when(queryService.getOverview(anyInt(), any()))
                .thenReturn(new FeatureUsageOverviewDTO(7, FROM, null, available, used, onlyAutomatic, unused, UserFeature.values().length - available, 0, 3, actions, views, 0, 0,
                        previousUse, previousUsed, List.of(), List.of(), Instant.now(), recordingSince, list, List.of(), List.of()));
    }

    private static UserFeature firstFeatureOf(ProductArea area) {
        return Arrays.stream(UserFeature.values()).filter(feature -> feature.getArea() == area).findFirst().orElseThrow();
    }

    private static Usage used(long actions, long views, long errors) {
        return new Usage(FeatureUsageStatus.USED, actions, views, 0, errors);
    }

    private static Usage unused() {
        return new Usage(FeatureUsageStatus.UNUSED, 0, 0, 0, 0);
    }

    private static Usage onlyAutomatic(long automatic) {
        return new Usage(FeatureUsageStatus.ONLY_AUTOMATIC, 0, 0, automatic, 0);
    }

    private record Usage(FeatureUsageStatus status, long actions, long views, long automatic, long errors, long previousUse) {

        static final Usage NOT_AVAILABLE = new Usage(FeatureUsageStatus.NOT_AVAILABLE, 0, 0, 0, 0, 0);

        Usage(FeatureUsageStatus status, long actions, long views, long automatic, long errors) {
            this(status, actions, views, automatic, errors, 0);
        }

        /** The same usage, with this many actions and views in the window before. */
        Usage after(long previousUse) {
            return new Usage(status, actions, views, automatic, errors, previousUse);
        }

        UserFeatureUsageDTO toDTO(UserFeature feature) {
            return new UserFeatureUsageDTO(feature, feature.getArea(), status, false, actions, views, automatic, 0, errors, 0, 0, 0, 0, null, null, List.of(), 1, true, previousUse,
                    List.of());
        }
    }
}
