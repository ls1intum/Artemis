package de.tum.cit.aet.artemis.core.service.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

class SystemHealthServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:30Z");

    private DefaultHealthContributorRegistry registry;

    private SystemHealthService service;

    @BeforeEach
    void setUp() {
        registry = new DefaultHealthContributorRegistry();
        service = new SystemHealthService(registry, new LocalDataProviderService());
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

        var overview = service.getOverview(NOW);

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

        var overview = service.getOverview(NOW);

        assertThat(overview.status()).isEqualTo("DEGRADED");
        assertThat(overview.degradedCount()).isEqualTo(2);
        assertThat(overview.downCount()).isZero();
    }

    @Test
    void theDiagramRendererIsAnOptionalIntegrationThatShowsItsAddress() {
        register("db", Health.up().build());
        register("plantuml", Health.status(ConnectorHealth.DEGRADED).withDetail(HealthDetails.URL, "http://[fcfe::a:4]:8079").build());

        var overview = service.getOverview(NOW);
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

        var overview = service.getOverview(NOW);

        assertThat(overview.status()).isEqualTo("DOWN");
        assertThat(overview.downCount()).isEqualTo(2);
        assertThat(overview.degradedCount()).isEqualTo(1);
    }

    @Test
    void unknownIsShownButIsNoProblem() {
        register("db", Health.up().build());
        register("sharing", Health.unknown().build());

        var overview = service.getOverview(NOW);

        assertThat(overview.status()).isEqualTo("UP");
        assertThat(overview.unknownCount()).isEqualTo(1);
        assertThat(find(overview, "sharing").status()).isEqualTo("UNKNOWN");
    }

    @Test
    void servicesAreGroupedInAFixedOrderAndUnlistedOnesGoLast() {
        register("athena", Health.up().build());
        register("somethingNew", Health.up().build());
        register("continuousIntegrationServer", Health.up().build());
        register("websocketBroker", Health.up().build());
        register("db", Health.up().build());

        var overview = service.getOverview(NOW);

        assertThat(overview.groups()).extracting(HealthGroupDTO::id).containsExactly("infrastructure", "build", "intelligence", "other");
        assertThat(overview.groups().getFirst().services()).extracting(ServiceHealthDTO::key).containsExactly("db", "websocketBroker");
        assertThat(overview.groups().getLast().services()).extracting(ServiceHealthDTO::key).containsExactly("somethingNew");
    }

    @Test
    void aGroupHasTheStatusOfItsWorstService() {
        register("pyris", Health.up().build());
        register("athena", Health.status(ConnectorHealth.DEGRADED).build());

        var group = service.getOverview(NOW).groups().getFirst();

        assertThat(group.id()).isEqualTo("intelligence");
        assertThat(group.status()).isEqualTo("DEGRADED");
    }

    @Test
    void conventionDetailsAreLiftedOutOfTheRawDetails() {
        var metric = HealthMetricDTO.count("buildAgents", 2, 3);
        register("continuousIntegrationServer", Health.up().withDetail(HealthDetails.PRODUCT, "Artemis Local CI").withDetail(HealthDetails.VERSION, " 1.2.3 ")
                .withDetail(HealthDetails.URL, "https://ci.example.org").withDetail(HealthDetails.METRICS, List.of(metric)).withDetail("other", "kept").build());

        var dto = find(service.getOverview(NOW), "continuousIntegrationServer");

        assertThat(dto.product()).isEqualTo("Artemis Local CI");
        assertThat(dto.version()).isEqualTo("1.2.3");
        assertThat(dto.url()).isEqualTo("https://ci.example.org");
        assertThat(dto.metrics()).containsExactly(metric);
        assertThat(dto.details()).containsOnlyKeys("other");
    }

    @Test
    void credentialsInAnUrlAreNeverShown() {
        register("athena", Health.up().withDetail(HealthDetails.URL, "https://user:secret@athena.example.org:8443/api").build());

        assertThat(find(service.getOverview(NOW), "athena").url()).isEqualTo("https://athena.example.org:8443/api");
    }

    @Test
    void credentialsInAJdbcUrlAreNeverShown() {
        register("db", Health.up().withDetail(HealthDetails.URL, "jdbc:postgresql://artemis:secret@db.example.org:5432/artemis?password=secret").build());

        assertThat(find(service.getOverview(NOW), "db").url()).isEqualTo("jdbc:postgresql://db.example.org:5432/artemis");
    }

    @Test
    void anImplausiblyLongVersionIsDropped() {
        register("athena", Health.up().withDetail(HealthDetails.VERSION, "x".repeat(200)).build());

        assertThat(find(service.getOverview(NOW), "athena").version()).isNull();
    }

    @Test
    void theIndicatorsOfSpringBootAreTranslated() {
        register("diskSpace", Health.up().withDetail("total", 1000L).withDetail("free", 250L).withDetail("threshold", 10L).build());
        register("mail", Health.up().withDetail("location", "smtp.example.org:587").build());
        register("db", Health.up().withDetail("database", "PostgreSQL").build());

        var overview = service.getOverview(NOW);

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

        var overview = service.getOverview(NOW);

        assertThat(find(overview, "pyris").status()).isEqualTo("DOWN");
        assertThat(overview.status()).isEqualTo("DOWN");
    }

    @Test
    void detailsAreReducedToJsonFriendlyValues() {
        register("athena", Health.up().withDetail("count", 3).withDetail("uri", URI.create("https://x.example.org")).withDetail("list", List.of(1, "two")).build());

        var details = find(service.getOverview(NOW), "athena").details();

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

        var history = find(service.getOverview(NOW), "athena").history();

        assertThat(history).hasSize(SystemHealthService.HISTORY_SIZE);
        assertThat(history.subList(0, 27)).containsOnly("NO_DATA");
        assertThat(history.subList(27, 30)).containsExactly("UP", "DEGRADED", "DEGRADED");
    }

    @Test
    void aServiceThatAppearedLaterHasNoDataBeforeItAppeared() {
        register("db", Health.up().build());
        service.recordSample(NOW.minusSeconds(60));
        register("athena", Health.up().build());

        var overview = service.getOverview(NOW);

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

        var athena = find(service.getOverview(NOW), "athena");

        assertThat(athena.status()).isEqualTo("DEGRADED");
        assertThat(athena.history().getLast()).isEqualTo("DEGRADED");
    }

    @Test
    void aRecordedFailureStaysVisibleInTheNewestEntryAfterTheServiceHasRecovered() {
        register("athena", Health.status(ConnectorHealth.DEGRADED).build());
        service.recordSample(NOW.minusSeconds(20));
        registry.unregisterContributor("athena");
        register("athena", Health.up().build());

        assertThat(find(service.getOverview(NOW), "athena").history().getLast()).isEqualTo("DEGRADED");
    }

    @Test
    void servicesOfThisNodeShowNoHistoryBecauseAnotherNodeRecordedIt() {
        register("diskSpace", Health.up().build());
        register("athena", Health.up().build());
        service.recordSample(NOW.minusSeconds(60));

        var overview = service.getOverview(NOW);

        assertThat(find(overview, "diskSpace").history()).isEmpty();
        assertThat(find(overview, "athena").history()).hasSize(SystemHealthService.HISTORY_SIZE);
    }

    @Test
    void anIndicatorThatDoesNotAnswerInTimeIsDownAndDoesNotDelayTheOthers() {
        var quickService = new SystemHealthService(registry, new LocalDataProviderService(), Duration.ofMillis(300));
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

        var overview = quickService.getOverview(NOW);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        assertThat(find(overview, "pyris").status()).isEqualTo("UP");
        assertThat(find(overview, "db").status()).isEqualTo("DOWN");
        assertThat(find(overview, "db").details().get("error").toString()).contains("No answer");
        assertThat(overview.status()).isEqualTo("DOWN");
        quickService.shutdown();
    }

    @Test
    void aResultThatCameAfterTheDeadlineIsNotTakenForAnAnswer() {
        var quickService = new SystemHealthService(registry, new LocalDataProviderService(), Duration.ofMillis(400));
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

        var overview = quickService.getOverview(NOW);

        assertThat(find(overview, "db").status()).isEqualTo("DOWN");
        assertThat(find(overview, "athena").status()).isEqualTo("DEGRADED");
        assertThat(find(overview, "plantuml").status()).isEqualTo("DEGRADED");
        quickService.shutdown();
    }

    @Test
    void anOptionalSystemThatDoesNotAnswerInTimeIsDegradedAndNotDown() {
        var quickService = new SystemHealthService(registry, new LocalDataProviderService(), Duration.ofMillis(300));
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

        var overview = quickService.getOverview(NOW);

        assertThat(find(overview, "pyris").status()).isEqualTo("DEGRADED");
        assertThat(overview.status()).isEqualTo("DEGRADED");
        quickService.shutdown();
    }

    @Test
    void indicatorsAreCheckedSideBySide() {
        var quickService = new SystemHealthService(registry, new LocalDataProviderService(), Duration.ofSeconds(5));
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

        quickService.getOverview(NOW);

        // four checks of 0.7 seconds would take 2.8 seconds one after the other
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(2000));
        quickService.shutdown();
    }

    @Test
    void secretsInTheTextOfAFailureAreNotShown() {
        register("athena", Health.down().withDetail("error", "I/O error on GET request for \"https://user:secret@athena.example.org/health?token=abc123&x=1\": refused").build());

        String error = find(service.getOverview(NOW), "athena").details().get("error").toString();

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

        var pyris = find(service.getOverview(NOW), "pyris");

        assertThat(pyris.status()).isEqualTo("DEGRADED");
        assertThat(pyris.details()).containsEntry("first", "UP").containsEntry("second", "DEGRADED");
    }

    @Test
    void anErrorOfAnIndicatorIsReportedAsDownAndDoesNotBreakTheOthers() {
        register("db", Health.up().build());
        registry.registerContributor("pyris", (HealthIndicator) () -> {
            throw new AssertionError("broken");
        });

        var overview = service.getOverview(NOW);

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
        var withHangingHistory = new SystemHealthService(registry, provider, Duration.ofMillis(300));
        register("athena", Health.up().build());

        long start = System.nanoTime();
        var athena = find(withHangingHistory.getOverview(NOW), "athena");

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
        var withBrokenHistory = new SystemHealthService(registry, provider);
        register("athena", Health.up().build());

        var athena = find(withBrokenHistory.getOverview(NOW), "athena");

        assertThat(athena.status()).isEqualTo("UP");
        assertThat(athena.history().getLast()).isEqualTo("UP");
        assertThat(athena.history().subList(0, SystemHealthService.HISTORY_SIZE - 1)).containsOnly("NO_DATA");
        withBrokenHistory.shutdown();
    }

    @Test
    void detailsAreReducedToValuesThatSerializeToJson() {
        register("athena", Health.up().withDetail("count", 3).withDetail("flag", true).withDetail("list", List.of("a", 1)).withDetail("map", Map.of("nested", "value"))
                .withDetail("uri", URI.create("https://athena.example.org")).build());

        var details = find(service.getOverview(NOW), "athena").details();

        assertThat(details).containsEntry("count", 3).containsEntry("flag", true).containsEntry("list", List.of("a", 1)).containsEntry("map", Map.of("nested", "value"))
                .containsEntry("uri", "https://athena.example.org");
    }
}
