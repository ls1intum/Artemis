package de.tum.cit.aet.artemis.core.service.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.health.contributor.CompositeHealthContributor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;

import de.tum.cit.aet.artemis.core.dto.health.HealthGroupDTO;
import de.tum.cit.aet.artemis.core.dto.health.HealthMetricDTO;
import de.tum.cit.aet.artemis.core.dto.health.ServiceHealthDTO;
import de.tum.cit.aet.artemis.core.dto.health.SystemHealthOverviewDTO;
import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;

class SystemHealthServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:30Z");

    private DefaultHealthContributorRegistry registry;

    private LocalDataProviderService provider;

    private SystemHealthService service;

    @BeforeEach
    void setUp() {
        registry = new DefaultHealthContributorRegistry();
        provider = new LocalDataProviderService();
        service = new SystemHealthService(registry, provider, JsonObjectMapper.get());
    }

    private AtomicInteger registerCounting(String name, Health health) {
        var calls = new AtomicInteger();
        registry.registerContributor(name, (HealthIndicator) () -> {
            calls.incrementAndGet();
            return health;
        });
        return calls;
    }

    private DistributedMap<String, String> snapshotMap() {
        return provider.getExpiringMap(SystemHealthService.SNAPSHOT_MAP_NAME, SystemHealthService.SNAPSHOT_TTL);
    }

    private void storeSnapshot(Instant checkedAt, ServiceHealthDTO... services) throws Exception {
        snapshotMap().put(SystemHealthService.SNAPSHOT_KEY,
                JsonObjectMapper.get().writeValueAsString(new SystemHealthService.StoredSnapshot(checkedAt.toEpochMilli(), List.of(services))));
    }

    private static ServiceHealthDTO dto(String key, String status) {
        return new ServiceHealthDTO(key, SystemHealthService.groupOf(key), status, null, null, null, 0, List.of(), Map.of(), List.of());
    }

    private void register(String name, Health health) {
        registry.registerContributor(name, (HealthIndicator) () -> health);
    }

    private static ServiceHealthDTO find(SystemHealthOverviewDTO overview, String key) {
        return overview.groups().stream().flatMap(group -> group.services().stream()).filter(service -> service.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void overallStatusIsUpWhenEveryServiceIsUp() {
        register("db", Health.up().build());
        register("athena", Health.up().build());

        var overview = service.getOverview(NOW, true);

        assertThat(overview.status()).isEqualTo("UP");
        assertThat(overview.serviceCount()).isEqualTo(2);
        assertThat(overview.degradedCount()).isZero();
        assertThat(overview.downCount()).isZero();
    }

    @Test
    void anOptionalSystemThatFailsMakesTheOverallStatusDegradedAndIsCounted() {
        register("db", Health.up().build());
        register("athena", Health.status(ConnectorHealth.DEGRADED).build());
        register("pyris", Health.status(ConnectorHealth.DEGRADED).build());

        var overview = service.getOverview(NOW, true);

        assertThat(overview.status()).isEqualTo("DEGRADED");
        assertThat(overview.degradedCount()).isEqualTo(2);
        assertThat(overview.downCount()).isZero();
    }

    @Test
    void theDiagramRendererIsAnOptionalIntegrationThatShowsItsAddress() {
        register("db", Health.up().build());
        register("plantuml", Health.status(ConnectorHealth.DEGRADED).withDetail(HealthDetails.URL, "http://[fcfe::a:4]:8079").build());

        var overview = service.getOverview(NOW, true);
        var renderer = find(overview, "plantuml");

        assertThat(overview.status()).isEqualTo("DEGRADED");
        assertThat(overview.downCount()).isZero();
        assertThat(overview.degradedCount()).isOne();
        assertThat(overview.groups()).filteredOn(group -> group.services().contains(renderer)).extracting(HealthGroupDTO::id).containsExactly("integrations");
        assertThat(renderer.url()).isEqualTo("http://[fcfe::a:4]:8079");
    }

    @Test
    void aCriticalComponentThatFailsWinsOverDegraded() {
        register("db", Health.down().build());
        register("athena", Health.status(ConnectorHealth.DEGRADED).build());
        register("readinessState", Health.outOfService().build());

        var overview = service.getOverview(NOW, true);

        assertThat(overview.status()).isEqualTo("DOWN");
        assertThat(overview.downCount()).isEqualTo(2);
        assertThat(overview.degradedCount()).isEqualTo(1);
    }

    @Test
    void unknownIsShownButIsNoProblem() {
        register("db", Health.up().build());
        register("sharing", Health.unknown().build());

        var overview = service.getOverview(NOW, true);

        assertThat(overview.status()).isEqualTo("UP");
        assertThat(overview.unknownCount()).isEqualTo(1);
        assertThat(find(overview, "sharing").status()).isEqualTo("UNKNOWN");
    }

    @Test
    void servicesAreGroupedInAFixedOrderAndUnlistedOnesGoLast() {
        register("athena", Health.up().build());
        register("logos", Health.up().withDetail(HealthDetails.VERSION, "v1.2.3").build());
        register("somethingNew", Health.up().build());
        register("continuousIntegrationServer", Health.up().build());
        register("websocketBroker", Health.up().build());
        register("db", Health.up().build());

        var overview = service.getOverview(NOW, true);

        assertThat(overview.groups()).extracting(HealthGroupDTO::id).containsExactly("infrastructure", "build", "intelligence", "other");
        assertThat(overview.groups().getFirst().services()).extracting(ServiceHealthDTO::key).containsExactly("db", "websocketBroker");
        assertThat(overview.groups().get(2).services()).extracting(ServiceHealthDTO::key).containsExactly("athena", "logos");
        assertThat(find(overview, "logos").version()).isEqualTo("v1.2.3");
        assertThat(overview.groups().getLast().services()).extracting(ServiceHealthDTO::key).containsExactly("somethingNew");
    }

    @Test
    void aGroupHasTheStatusOfItsWorstService() {
        register("pyris", Health.up().build());
        register("athena", Health.status(ConnectorHealth.DEGRADED).build());

        var group = service.getOverview(NOW, true).groups().getFirst();

        assertThat(group.id()).isEqualTo("intelligence");
        assertThat(group.status()).isEqualTo("DEGRADED");
    }

    @Test
    void conventionDetailsAreLiftedOutOfTheRawDetails() {
        var metric = HealthMetricDTO.count("buildAgents", 2, 3);
        register("continuousIntegrationServer", Health.up().withDetail(HealthDetails.PRODUCT, "Artemis Local CI").withDetail(HealthDetails.VERSION, " 1.2.3 ")
                .withDetail(HealthDetails.URL, "https://ci.example.org").withDetail(HealthDetails.METRICS, List.of(metric)).withDetail("other", "kept").build());

        var dto = find(service.getOverview(NOW, true), "continuousIntegrationServer");

        assertThat(dto.product()).isEqualTo("Artemis Local CI");
        assertThat(dto.version()).isEqualTo("1.2.3");
        assertThat(dto.url()).isEqualTo("https://ci.example.org");
        assertThat(dto.metrics()).containsExactly(metric);
        assertThat(dto.details()).containsOnlyKeys("other");
    }

    @Test
    void credentialsInAnUrlAreNeverShown() {
        register("athena", Health.up().withDetail(HealthDetails.URL, "https://user:secret@athena.example.org:8443/api").build());

        assertThat(find(service.getOverview(NOW, true), "athena").url()).isEqualTo("https://athena.example.org:8443/api");
    }

    @Test
    void credentialsInAJdbcUrlAreNeverShown() {
        register("db", Health.up().withDetail(HealthDetails.URL, "jdbc:postgresql://artemis:secret@db.example.org:5432/artemis?password=secret").build());

        assertThat(find(service.getOverview(NOW, true), "db").url()).isEqualTo("jdbc:postgresql://db.example.org:5432/artemis");
    }

    @Test
    void anImplausiblyLongVersionIsDropped() {
        register("athena", Health.up().withDetail(HealthDetails.VERSION, "x".repeat(200)).build());

        assertThat(find(service.getOverview(NOW, true), "athena").version()).isNull();
    }

    @Test
    void theIndicatorsOfSpringBootAreTranslated() {
        register("diskSpace", Health.up().withDetail("total", 1000L).withDetail("free", 250L).withDetail("threshold", 10L).build());
        register("mail", Health.up().withDetail("location", "smtp.example.org:587").build());
        register("db", Health.up().withDetail("database", "PostgreSQL").build());

        var overview = service.getOverview(NOW, true);

        assertThat(find(overview, "diskSpace").metrics()).containsExactly(HealthMetricDTO.bytes("diskSpace", 750, 1000));
        var mail = find(overview, "mail");
        assertThat(mail.product()).isEqualTo("SMTP");
        assertThat(mail.url()).isEqualTo("smtp.example.org:587");
        assertThat(mail.details()).doesNotContainKey("location");
        assertThat(find(overview, "db").product()).isEqualTo("PostgreSQL");
    }

    @Test
    void anIndicatorThatThrowsIsDownAndDoesNotBreakTheOverview() {
        registry.registerContributor("pyris", (HealthIndicator) () -> {
            throw new IllegalStateException("boom");
        });
        register("db", Health.up().build());

        var overview = service.getOverview(NOW, true);

        assertThat(find(overview, "pyris").status()).isEqualTo("DOWN");
        assertThat(overview.status()).isEqualTo("DOWN");
    }

    @Test
    void detailsAreReducedToJsonFriendlyValues() {
        register("athena", Health.up().withDetail("count", 3).withDetail("uri", URI.create("https://x.example.org")).withDetail("list", List.of(1, "two")).build());

        var details = find(service.getOverview(NOW, true), "athena").details();

        assertThat(details).containsEntry("count", 3).containsEntry("uri", "https://x.example.org").containsEntry("list", List.of(1, "two"));
    }

    @Test
    void theHistoryShowsThirtyEntriesWithGapsAndTheLiveStatusAtTheEnd() {
        register("athena", Health.up().build());
        service.recordSample(NOW.minusSeconds(120));
        // the service fails after the second sample
        registry.unregisterContributor("athena");
        register("athena", Health.status(ConnectorHealth.DEGRADED).build());
        service.recordSample(NOW.minusSeconds(60));

        var history = find(service.getOverview(NOW, true), "athena").history();

        assertThat(history).hasSize(SystemHealthService.HISTORY_SIZE);
        assertThat(history.subList(0, 27)).containsOnly("NO_DATA");
        assertThat(history.subList(27, 30)).containsExactly("UP", "DEGRADED", "DEGRADED");
    }

    @Test
    void aServiceThatAppearedLaterHasNoDataBeforeItAppeared() {
        register("db", Health.up().build());
        service.recordSample(NOW.minusSeconds(60));
        register("athena", Health.up().build());

        var overview = service.getOverview(NOW, true);

        assertThat(find(overview, "athena").history()).containsOnly("NO_DATA", "UP");
        assertThat(find(overview, "athena").history().get(28)).isEqualTo("NO_DATA");
        assertThat(find(overview, "db").history().get(28)).isEqualTo("UP");
    }

    @Test
    void theHistoryEncodingRoundTrips() {
        Map<String, String> statuses = Map.of("db", "UP", "athena", "DEGRADED");

        assertThat(SystemHealthService.decode(SystemHealthService.encode(statuses))).isEqualTo(statuses);
        assertThat(SystemHealthService.decode("")).isEmpty();
    }

    @Test
    void theNewestEntryNeverContradictsTheLiveStatusWhenTheCurrentMinuteWasRecordedEarlier() {
        register("athena", Health.up().build());
        // recorded earlier in the same minute, when the service still worked
        service.recordSample(NOW.minusSeconds(20));
        registry.unregisterContributor("athena");
        register("athena", Health.status(ConnectorHealth.DEGRADED).build());

        var athena = find(service.getOverview(NOW, true), "athena");

        assertThat(athena.status()).isEqualTo("DEGRADED");
        assertThat(athena.history().getLast()).isEqualTo("DEGRADED");
    }

    @Test
    void aRecordedFailureStaysVisibleInTheNewestEntryAfterTheServiceHasRecovered() {
        register("athena", Health.status(ConnectorHealth.DEGRADED).build());
        service.recordSample(NOW.minusSeconds(20));
        registry.unregisterContributor("athena");
        register("athena", Health.up().build());

        assertThat(find(service.getOverview(NOW, true), "athena").history().getLast()).isEqualTo("DEGRADED");
    }

    @Test
    void servicesOfThisNodeShowNoHistoryBecauseAnotherNodeRecordedIt() {
        register("diskSpace", Health.up().build());
        register("athena", Health.up().build());
        service.recordSample(NOW.minusSeconds(60));

        var overview = service.getOverview(NOW, true);

        assertThat(find(overview, "diskSpace").history()).isEmpty();
        assertThat(find(overview, "athena").history()).hasSize(SystemHealthService.HISTORY_SIZE);
    }

    @Test
    void anIndicatorThatDoesNotAnswerInTimeIsDownAndDoesNotDelayTheOthers() {
        var quickService = new SystemHealthService(registry, new LocalDataProviderService(), JsonObjectMapper.get(), Duration.ofMillis(300));
        register("pyris", Health.up().build());
        registry.registerContributor("db", (HealthIndicator) () -> {
            try {
                Thread.sleep(Duration.ofSeconds(20));
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Health.up().build();
        });
        long start = System.nanoTime();

        var overview = quickService.getOverview(NOW, true);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        assertThat(find(overview, "pyris").status()).isEqualTo("UP");
        assertThat(find(overview, "db").status()).isEqualTo("DOWN");
        assertThat(find(overview, "db").details().get("error").toString()).contains("No answer");
        assertThat(overview.status()).isEqualTo("DOWN");
        quickService.shutdown();
    }

    @Test
    void aResultThatCameAfterTheDeadlineIsNotTakenForAnAnswer() {
        var quickService = new SystemHealthService(registry, new LocalDataProviderService(), JsonObjectMapper.get(), Duration.ofMillis(400));
        registry.registerContributor("db", (HealthIndicator) () -> {
            try {
                Thread.sleep(Duration.ofMillis(900));
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Health.up().build();
        });
        for (var optional : new String[] { "athena", "plantuml" }) {
            registry.registerContributor(optional, (HealthIndicator) () -> {
                try {
                    Thread.sleep(Duration.ofMillis(500));
                }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return Health.up().build();
            });
        }

        var overview = quickService.getOverview(NOW, true);

        assertThat(find(overview, "db").status()).isEqualTo("DOWN");
        assertThat(find(overview, "athena").status()).isEqualTo("DEGRADED");
        assertThat(find(overview, "plantuml").status()).isEqualTo("DEGRADED");
        quickService.shutdown();
    }

    @Test
    void anOptionalSystemThatDoesNotAnswerInTimeIsDegradedAndNotDown() {
        var quickService = new SystemHealthService(registry, new LocalDataProviderService(), JsonObjectMapper.get(), Duration.ofMillis(300));
        register("db", Health.up().build());
        registry.registerContributor("pyris", (HealthIndicator) () -> {
            try {
                Thread.sleep(Duration.ofSeconds(20));
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Health.up().build();
        });

        var overview = quickService.getOverview(NOW, true);

        assertThat(find(overview, "pyris").status()).isEqualTo("DEGRADED");
        assertThat(overview.status()).isEqualTo("DEGRADED");
        quickService.shutdown();
    }

    @Test
    void indicatorsAreCheckedSideBySide() {
        var quickService = new SystemHealthService(registry, new LocalDataProviderService(), JsonObjectMapper.get(), Duration.ofSeconds(5));
        for (String name : List.of("pyris", "athena", "weaviate", "mail")) {
            registry.registerContributor(name, (HealthIndicator) () -> {
                try {
                    Thread.sleep(Duration.ofMillis(700));
                }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return Health.up().build();
            });
        }
        long start = System.nanoTime();

        quickService.getOverview(NOW, true);

        // four checks of 0.7 seconds would take 2.8 seconds one after the other
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(2000));
        quickService.shutdown();
    }

    @Test
    void secretsInTheTextOfAFailureAreNotShown() {
        register("athena", Health.down().withDetail("error", "I/O error on GET request for \"https://user:secret@athena.example.org/health?token=abc123&x=1\": refused").build());

        String error = find(service.getOverview(NOW, true), "athena").details().get("error").toString();

        assertThat(error).doesNotContain("secret").doesNotContain("abc123").contains("https://athena.example.org/health?token=***&x=1");
    }

    @Test
    void aMalformedHistoryEntryDoesNotBreakTheOverview() {
        assertThat(SystemHealthService.decode("garbage;=UP;db=")).containsEntry("db", "");
        assertThat(SystemHealthService.decode(";;")).isEmpty();
    }

    @Test
    void aCompositeIsAsGoodAsItsWorstMemberAndListsTheMembers() {
        registry.registerContributor("pyris", CompositeHealthContributor
                .fromMap(Map.of("first", (HealthIndicator) () -> Health.up().build(), "second", (HealthIndicator) () -> Health.status(ConnectorHealth.DEGRADED).build())));

        var pyris = find(service.getOverview(NOW, true), "pyris");

        assertThat(pyris.status()).isEqualTo("DEGRADED");
        assertThat(pyris.details()).containsEntry("first", "UP").containsEntry("second", "DEGRADED");
    }

    @Test
    void anErrorOfAnIndicatorIsReportedAsDownAndDoesNotBreakTheOthers() {
        register("db", Health.up().build());
        registry.registerContributor("pyris", (HealthIndicator) () -> {
            throw new AssertionError("broken");
        });

        var overview = service.getOverview(NOW, true);

        assertThat(find(overview, "db").status()).isEqualTo("UP");
        assertThat(find(overview, "pyris").status()).isEqualTo("DOWN");
    }

    @Test
    void theOverviewDoesNotWaitLongerThanACheckMayTakeForTheHistory() {
        DistributedDataProvider provider = mock(DistributedDataProvider.class);
        DistributedMap<Long, String> hangingHistory = mock();
        when(provider.<Long, String>getExpiringMap(anyString(), any())).thenReturn(hangingHistory);
        when(hangingHistory.getAll(any())).thenAnswer(invocation -> {
            Thread.sleep(Duration.ofSeconds(20));
            return Map.of();
        });
        var withHangingHistory = new SystemHealthService(registry, provider, JsonObjectMapper.get(), Duration.ofMillis(300));
        register("athena", Health.up().build());

        long start = System.nanoTime();
        var athena = find(withHangingHistory.getOverview(NOW, true), "athena");

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        assertThat(athena.status()).isEqualTo("UP");
        assertThat(athena.history().getLast()).isEqualTo("UP");
        withHangingHistory.shutdown();
    }

    @Test
    void theOverviewIsShownEvenIfTheHistoryCannotBeRead() {
        DistributedDataProvider provider = mock(DistributedDataProvider.class);
        DistributedMap<Long, String> brokenHistory = mock();
        when(provider.<Long, String>getExpiringMap(anyString(), any())).thenReturn(brokenHistory);
        when(brokenHistory.getAll(any())).thenThrow(new IllegalStateException("not reachable"));
        var withBrokenHistory = new SystemHealthService(registry, provider, JsonObjectMapper.get());
        register("athena", Health.up().build());

        var athena = find(withBrokenHistory.getOverview(NOW, true), "athena");

        assertThat(athena.status()).isEqualTo("UP");
        assertThat(athena.history().getLast()).isEqualTo("UP");
        assertThat(athena.history().subList(0, SystemHealthService.HISTORY_SIZE - 1)).containsOnly("NO_DATA");
        withBrokenHistory.shutdown();
    }

    @Test
    void detailsAreReducedToValuesThatSerializeToJson() {
        register("athena", Health.up().withDetail("count", 3).withDetail("flag", true).withDetail("list", List.of("a", 1)).withDetail("map", Map.of("nested", "value"))
                .withDetail("uri", URI.create("https://athena.example.org")).build());

        var details = find(service.getOverview(NOW, true), "athena").details();

        assertThat(details).containsEntry("count", 3).containsEntry("flag", true).containsEntry("list", List.of("a", 1)).containsEntry("map", Map.of("nested", "value"))
                .containsEntry("uri", "https://athena.example.org");
    }

    @Test
    void aLiveCheckStoresASnapshotThatTheNextRequestServesWithoutCheckingAgain() {
        var athenaChecks = registerCounting("athena", Health.up().build());

        service.getOverview(NOW, true);
        var overview = service.getOverview(NOW.plusSeconds(5), false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(find(overview, "athena").status()).isEqualTo("UP");
        assertThat(overview.ageSeconds()).isEqualTo(5);
    }

    @Test
    void aLiveCheckReportsAnAgeOfZero() {
        register("athena", Health.up().build());

        assertThat(service.getOverview(NOW, true).ageSeconds()).isZero();
    }

    @Test
    void withoutASnapshotTheDefaultRequestChecksLive() {
        var athenaChecks = registerCounting("athena", Health.up().build());

        var overview = service.getOverview(NOW, false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(overview.ageSeconds()).isZero();
        assertThat(find(overview, "athena").status()).isEqualTo("UP");
    }

    @Test
    void aCorruptSnapshotFallsBackToTheLiveCheck() {
        var athenaChecks = registerCounting("athena", Health.up().build());
        snapshotMap().put(SystemHealthService.SNAPSHOT_KEY, "{not json");

        var overview = service.getOverview(NOW, false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(find(overview, "athena").status()).isEqualTo("UP");
    }

    @Test
    void theAgeIsNeverNegativeWhenTheSnapshotComesFromANodeWhoseClockIsAhead() throws Exception {
        register("athena", Health.up().build());
        storeSnapshot(NOW.plusSeconds(3), dto("athena", "UP"));

        assertThat(service.getOverview(NOW, false).ageSeconds()).isZero();
    }

    @Test
    void nodeLocalServicesAreCheckedLiveEvenWhenASnapshotExists() {
        var diskChecks = registerCounting("diskSpace", Health.up().build());
        var athenaChecks = registerCounting("athena", Health.up().build());

        service.getOverview(NOW, true);
        var overview = service.getOverview(NOW.plusSeconds(5), false);

        assertThat(diskChecks).hasValue(2);
        assertThat(athenaChecks).hasValue(1);
        assertThat(find(overview, "diskSpace").history()).isEmpty();
    }

    @Test
    void cachedHealthShowsTheRendererAddressAndStatusOfThisCore() throws Exception {
        register("athena", Health.up().build());
        register("plantuml", Health.status(ConnectorHealth.DEGRADED).withDetail(HealthDetails.URL, "http://localhost:8079").build());
        storeSnapshot(NOW, dto("athena", "UP"), dto("plantuml", "UP"));

        var renderer = find(service.getOverview(NOW.plusSeconds(1), false), "plantuml");

        assertThat(renderer.status()).isEqualTo("DEGRADED");
        assertThat(renderer.url()).isEqualTo("http://localhost:8079");
        assertThat(renderer.history()).isEmpty();
    }

    @Test
    void aNodeLocalServiceInTheSnapshotOfAnotherNodeIsNotShown() throws Exception {
        register("diskSpace", Health.up().build());
        register("athena", Health.up().build());
        storeSnapshot(NOW, dto("diskSpace", "DOWN"), dto("athena", "UP"));

        var overview = service.getOverview(NOW.plusSeconds(1), false);

        assertThat(find(overview, "diskSpace").status()).isEqualTo("UP");
        assertThat(find(overview, "diskSpace").history()).isEmpty();
        assertThat(overview.serviceCount()).isEqualTo(2);
    }

    @Test
    void aSnapshotKeepsTheDetailsMetricsVersionAndResponseTime() {
        var metric = HealthMetricDTO.count("buildAgents", 0, 3);
        var checks = registerCounting("continuousIntegrationServer", Health.up().withDetail(HealthDetails.PRODUCT, "Artemis Local CI").withDetail(HealthDetails.VERSION, "1.2.3")
                .withDetail(HealthDetails.URL, "https://ci.example.org").withDetail(HealthDetails.METRICS, List.of(metric)).withDetail("other", "kept").build());

        var live = find(service.getOverview(NOW, true), "continuousIntegrationServer");
        var cached = find(service.getOverview(NOW.plusSeconds(2), false), "continuousIntegrationServer");

        assertThat(checks).hasValue(1);
        assertThat(cached.product()).isEqualTo(live.product());
        assertThat(cached.version()).isEqualTo(live.version());
        assertThat(cached.url()).isEqualTo(live.url());
        assertThat(cached.responseTimeMs()).isEqualTo(live.responseTimeMs());
        assertThat(cached.metrics()).containsExactly(metric);
        assertThat(cached.details()).isEqualTo(live.details());
    }

    @Test
    void theHistoryIsReadFreshOnARequestThatIsServedFromTheSnapshot() {
        var athenaChecks = registerCounting("athena", Health.up().build());
        service.recordSample(NOW.minusSeconds(60));
        service.recordSample(NOW);

        var history = find(service.getOverview(NOW.plusSeconds(20), false), "athena").history();

        assertThat(athenaChecks).hasValue(2);
        assertThat(history).hasSize(SystemHealthService.HISTORY_SIZE);
        assertThat(history.subList(0, 28)).containsOnly("NO_DATA");
        assertThat(history.subList(28, 30)).containsExactly("UP", "UP");
    }

    @Test
    void recordingASampleAlsoStoresTheSnapshot() {
        var athenaChecks = registerCounting("athena", Health.up().build());

        service.recordSample(NOW);
        var overview = service.getOverview(NOW.plusSeconds(3), false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(overview.ageSeconds()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = { "{}", "{\"services\":null}", "{\"services\":[null]}", "{\"services\":[{\"status\":\"UP\"}]}",
            "{\"services\":[{\"key\":\"athena\",\"group\":\"intelligence\"}]}", "{\"checkedAtEpochMs\":1,\"services\":[{\"key\":\"athena\",\"group\":\"intelligence\"}]}" })
    void aSnapshotThatIsValidJsonButIncompleteFallsBackToTheLiveCheck(String stored) {
        var athenaChecks = registerCounting("athena", Health.up().build());
        snapshotMap().put(SystemHealthService.SNAPSHOT_KEY, stored);

        var overview = service.getOverview(NOW, false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(find(overview, "athena").status()).isEqualTo("UP");
    }

    @ParameterizedTest
    @ValueSource(longs = { Long.MIN_VALUE, -1, 0, Long.MAX_VALUE })
    void aSnapshotWithAnImplausibleTimeFallsBackToTheLiveCheck(long checkedAtEpochMs) throws Exception {
        var athenaChecks = registerCounting("athena", Health.up().build());
        storeSnapshot(Instant.ofEpochMilli(checkedAtEpochMs), dto("athena", "DOWN"));

        var overview = service.getOverview(NOW, false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(find(overview, "athena").status()).isEqualTo("UP");
        assertThat(overview.ageSeconds()).isZero();
    }

    @Test
    void aSnapshotThatHasOutlivedItsExpiryIsNotServed() throws Exception {
        var athenaChecks = registerCounting("athena", Health.up().build());
        storeSnapshot(NOW.minus(SystemHealthService.SNAPSHOT_TTL).minusSeconds(1), dto("athena", "DOWN"));

        var overview = service.getOverview(NOW, false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(find(overview, "athena").status()).isEqualTo("UP");
    }

    @Test
    void anOldSnapshotDoesNotPaintItsStatusIntoTheCurrentMinuteOfTheHistory() {
        registerCounting("athena", Health.status(ConnectorHealth.DEGRADED).build());
        service.recordSample(NOW.minusSeconds(240));

        var history = find(service.getOverview(NOW, false), "athena").history();

        // the failure stays in the minute in which it was recorded, and the current minute has no data yet
        assertThat(history.get(SystemHealthService.HISTORY_SIZE - 1 - 4)).isEqualTo("DEGRADED");
        assertThat(history.getLast()).isEqualTo("NO_DATA");
    }

    @Test
    void aSnapshotThatLacksAServiceRegisteredOnThisNodeFallsBackToTheLiveCheck() throws Exception {
        var athenaChecks = registerCounting("athena", Health.up().build());
        register("pyris", Health.status(ConnectorHealth.DEGRADED).build());
        storeSnapshot(NOW, dto("athena", "UP"));

        var overview = service.getOverview(NOW.plusSeconds(1), false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(find(overview, "pyris").status()).isEqualTo("DEGRADED");
        assertThat(overview.ageSeconds()).isZero();
    }

    @Test
    void aSnapshotWithAServiceThatThisNodeDoesNotHaveFallsBackToTheLiveCheck() throws Exception {
        var athenaChecks = registerCounting("athena", Health.up().build());
        storeSnapshot(NOW, dto("athena", "UP"), dto("pyris", "UP"));

        var overview = service.getOverview(NOW.plusSeconds(1), false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(overview.serviceCount()).isEqualTo(1);
    }

    @Test
    void aCheckThatWasMadeEarlierDoesNotReplaceANewerSnapshot() throws Exception {
        var athenaChecks = registerCounting("athena", Health.up().build());
        storeSnapshot(NOW, dto("athena", "DOWN"));

        service.recordSample(NOW.minusSeconds(3));
        var overview = service.getOverview(NOW.plusSeconds(1), false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(find(overview, "athena").status()).isEqualTo("DOWN");
    }

    @Test
    void aNewerCheckReplacesAnOlderSnapshot() throws Exception {
        register("athena", Health.up().build());
        storeSnapshot(NOW.minusSeconds(30), dto("athena", "DOWN"));

        service.recordSample(NOW);
        var overview = service.getOverview(NOW.plusSeconds(1), false);

        assertThat(find(overview, "athena").status()).isEqualTo("UP");
    }

    @Test
    void theAgeOfAStoredCheckIncludesTheTimeThatTheRequestSpentWaiting() throws Exception {
        register("athena", Health.up().build());
        registry.registerContributor("ping", (HealthIndicator) () -> {
            try {
                Thread.sleep(1200);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Health.up().build();
        });
        storeSnapshot(NOW.minusMillis(14_900), dto("athena", "UP"));

        var overview = service.getOverview(NOW, false);

        // 14.9 s old when the request came in, and the request took 1.2 s
        assertThat(overview.ageSeconds()).isGreaterThanOrEqualTo(16);
    }

    @Test
    void aSlowCheckThatUsedTheWholeTimeDoesNotPreventTheSnapshotFromBeingStored() {
        registry.registerContributor("athena", (HealthIndicator) () -> {
            try {
                Thread.sleep(Duration.ofSeconds(20));
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Health.up().build();
        });
        var withShortDeadline = new SystemHealthService(registry, provider, JsonObjectMapper.get(), Duration.ofMillis(500));

        var athena = find(withShortDeadline.getOverview(NOW, true), "athena");

        assertThat(athena.status()).isEqualTo("DEGRADED");
        assertThat(snapshotMap().get(SystemHealthService.SNAPSHOT_KEY)).isNotNull();
        withShortDeadline.shutdown();
    }

    @Test
    void aSnapshotThatIsDatedFarAheadOfThisNodeIsNotServed() throws Exception {
        var athenaChecks = registerCounting("athena", Health.up().build());
        storeSnapshot(NOW.plusSeconds(30), dto("athena", "DOWN"));

        var overview = service.getOverview(NOW, false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(find(overview, "athena").status()).isEqualTo("UP");
    }

    @Test
    void aSnapshotThatIsDatedFarAheadDoesNotSuppressTheResultOfALaterCheck() throws Exception {
        register("athena", Health.status(ConnectorHealth.DEGRADED).build());
        storeSnapshot(NOW.plusSeconds(30), dto("athena", "UP"));

        service.recordSample(NOW);

        var stored = JsonObjectMapper.get().readValue(snapshotMap().get(SystemHealthService.SNAPSHOT_KEY), SystemHealthService.StoredSnapshot.class);
        assertThat(stored.checkedAtEpochMs()).isEqualTo(NOW.toEpochMilli());
    }

    @Test
    void aSnapshotThatWasRejectedForItsTimeDoesNotSuppressTheResultOfASlowCheck() throws Exception {
        registry.registerContributor("athena", (HealthIndicator) () -> {
            try {
                Thread.sleep(800);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Health.status(ConnectorHealth.DEGRADED).build();
        });
        // 5.6 s ahead of the request is too far. While the check runs, it comes within the tolerance of the time of the answer, which must not make it count again.
        storeSnapshot(NOW.plusMillis(5600), dto("athena", "UP"));

        service.getOverview(NOW, true);

        var stored = JsonObjectMapper.get().readValue(snapshotMap().get(SystemHealthService.SNAPSHOT_KEY), SystemHealthService.StoredSnapshot.class);
        assertThat(stored.checkedAtEpochMs()).isEqualTo(NOW.toEpochMilli());
    }

    @Test
    void theHistoryOfTheCurrentMinuteIsReadWhileTheSnapshotIsWritten() {
        DistributedDataProvider provider = mock(DistributedDataProvider.class);
        DistributedMap<Long, String> hangingMap = mock();
        when(provider.<Long, String>getExpiringMap(anyString(), any())).thenReturn(hangingMap);
        AtomicLong writeStarted = new AtomicLong();
        AtomicLong currentMinuteReadStarted = new AtomicLong();
        doAnswer(invocation -> {
            writeStarted.set(System.nanoTime());
            Thread.sleep(Duration.ofSeconds(20));
            return null;
        }).when(hangingMap).put(any(), any());
        when(hangingMap.getAll(any())).thenAnswer(invocation -> {
            Set<Long> slots = invocation.getArgument(0);
            if (slots.size() == 1) {
                currentMinuteReadStarted.set(System.nanoTime());
                Thread.sleep(Duration.ofSeconds(20));
            }
            return Map.of();
        });
        var withHangingStore = new SystemHealthService(registry, provider, JsonObjectMapper.get(), Duration.ofSeconds(1));
        register("athena", Health.up().build());

        withHangingStore.getOverview(NOW, true);

        // Started one after the other, the second would wait for the end of the first
        assertThat(currentMinuteReadStarted.get()).isNotZero();
        assertThat(Duration.ofNanos(currentMinuteReadStarted.get() - writeStarted.get())).isLessThan(Duration.ofMillis(500));
        withHangingStore.shutdown();
    }

    @Test
    void aSnapshotWithAStatusThatThePageDoesNotKnowFallsBackToTheLiveCheck() throws Exception {
        var athenaChecks = registerCounting("athena", Health.status(ConnectorHealth.DEGRADED).build());
        storeSnapshot(NOW, dto("athena", "OUT_OF_SERVICE"));

        var overview = service.getOverview(NOW.plusSeconds(1), false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(find(overview, "athena").status()).isEqualTo("DEGRADED");
    }

    @Test
    void aSnapshotWithTheSameServiceTwiceFallsBackToTheLiveCheck() throws Exception {
        var athenaChecks = registerCounting("athena", Health.up().build());
        storeSnapshot(NOW, dto("athena", "DOWN"), dto("athena", "DOWN"));

        var overview = service.getOverview(NOW.plusSeconds(1), false);

        assertThat(athenaChecks).hasValue(1);
        assertThat(overview.serviceCount()).isEqualTo(1);
        assertThat(overview.status()).isEqualTo("UP");
    }

    @Test
    void aSnapshotWhoseServiceHasAGroupThatCannotBeShownFallsBackToTheLiveCheck() throws Exception {
        var dbChecks = registerCounting("db", Health.up().build());
        storeSnapshot(NOW, new ServiceHealthDTO("db", "database", "DOWN", null, null, null, 0, List.of(), Map.of(), List.of()));

        var overview = service.getOverview(NOW.plusSeconds(1), false);

        assertThat(dbChecks).hasValue(1);
        assertThat(find(overview, "db").status()).isEqualTo("UP");
    }

    @Test
    void aSampleThatIsRecordedWhileTheChecksRunReachesTheNewestEntry() {
        DistributedMap<Long, String> historyMap = provider.getExpiringMap(SystemHealthService.HISTORY_MAP_NAME, Duration.ofHours(1));
        long slot = NOW.toEpochMilli() / SystemHealthService.SAMPLE_INTERVAL.toMillis();
        registry.registerContributor("athena", (HealthIndicator) () -> {
            try {
                Thread.sleep(200);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            historyMap.put(slot, SystemHealthService.encode(Map.of("athena", "DEGRADED")));
            return Health.up().build();
        });

        var athena = find(service.getOverview(NOW, true), "athena");

        assertThat(athena.status()).isEqualTo("UP");
        assertThat(athena.history().getLast()).isEqualTo("DEGRADED");
    }

    @Test
    void aHangingSnapshotReadLeavesTheLiveCheckItsOwnTime() {
        DistributedDataProvider provider = mock(DistributedDataProvider.class);
        DistributedMap<Long, String> hangingMap = mock();
        when(provider.<Long, String>getExpiringMap(anyString(), any())).thenReturn(hangingMap);
        when(hangingMap.getAll(any())).thenReturn(Map.of());
        when(hangingMap.get(any())).thenAnswer(invocation -> {
            Thread.sleep(Duration.ofSeconds(20));
            return null;
        });
        registry.registerContributor("athena", (HealthIndicator) () -> {
            try {
                Thread.sleep(Duration.ofSeconds(20));
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Health.up().build();
        });
        var withHangingRead = new SystemHealthService(registry, provider, JsonObjectMapper.get(), Duration.ofSeconds(1));

        long start = System.nanoTime();
        var athena = find(withHangingRead.getOverview(NOW, false), "athena");

        // the lookup of the snapshot and the check do not each take the whole time
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1800));
        assertThat(athena.status()).isEqualTo("DEGRADED");
        withHangingRead.shutdown();
    }

    @Test
    void aLiveCheckDoesNotWaitForADistributedWriteThatHangs() {
        DistributedDataProvider provider = mock(DistributedDataProvider.class);
        DistributedMap<Long, String> hangingMap = mock();
        when(provider.<Long, String>getExpiringMap(anyString(), any())).thenReturn(hangingMap);
        when(hangingMap.getAll(any())).thenReturn(Map.of());
        doAnswer(invocation -> {
            Thread.sleep(Duration.ofSeconds(20));
            return null;
        }).when(hangingMap).put(any(), any());
        var withHangingWrite = new SystemHealthService(registry, provider, JsonObjectMapper.get(), Duration.ofMillis(300));
        register("athena", Health.up().build());

        long start = System.nanoTime();
        var athena = find(withHangingWrite.getOverview(NOW, true), "athena");

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        assertThat(athena.status()).isEqualTo("UP");
        withHangingWrite.shutdown();
    }

    @Test
    void aRequestWhoseSnapshotReadHangsFallsBackToTheLiveCheckWithinOneDeadline() {
        DistributedDataProvider provider = mock(DistributedDataProvider.class);
        DistributedMap<Long, String> hangingMap = mock();
        when(provider.<Long, String>getExpiringMap(anyString(), any())).thenReturn(hangingMap);
        when(hangingMap.get(any())).thenAnswer(invocation -> {
            Thread.sleep(Duration.ofSeconds(20));
            return null;
        });
        when(hangingMap.getAll(any())).thenAnswer(invocation -> {
            Thread.sleep(Duration.ofSeconds(20));
            return Map.of();
        });
        var withHangingReads = new SystemHealthService(registry, provider, JsonObjectMapper.get(), Duration.ofMillis(300));
        register("athena", Health.up().build());

        long start = System.nanoTime();
        var athena = find(withHangingReads.getOverview(NOW, false), "athena");

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        assertThat(athena.status()).isEqualTo("UP");
        withHangingReads.shutdown();
    }
}
