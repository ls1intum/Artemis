package de.tum.cit.aet.artemis.core.service.distributed;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_BUILDAGENT;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_TEST_BUILDAGENT;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.redisson.api.RedissonClient;
import org.redisson.codec.Kryo5Codec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.DockerClientFactory;

import com.redis.testcontainers.RedisContainer;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.JobTimingInfo;
import de.tum.cit.aet.artemis.buildagent.dto.RepositoryInfo;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.redisson.RedissonDistributedDataProviderService;
import de.tum.cit.aet.artemis.localci.service.DistributedDataAccessService;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.shared.ValkeyTestContainerFactory;

@SpringBootTest
@ActiveProfiles({ PROFILE_BUILDAGENT, PROFILE_TEST_BUILDAGENT })
@TestPropertySource(properties = { "artemis.continuous-integration.data-store=Redis", "spring.data.redis.client-name=artemis-node-1" })
// requires docker for testContainers to start test redis instance
@EnabledIf("isDockerAvailable")
class RedissonDistributedDataTest extends AbstractDistributedDataTest {

    @Autowired
    protected RedissonDistributedDataProviderService redissonDistributedDataProvider;

    @Autowired
    private RedissonClient redis;

    @Autowired
    private DistributedDataAccessService data;

    private static RedisContainer valkey;

    static boolean isDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        }
        catch (Exception e) {
            return false;
        }
    }

    @BeforeAll
    static void beforeAll() {
        valkey = ValkeyTestContainerFactory.create();
        valkey.start();
        System.setProperty("spring.data.redis.host", valkey.getHost());
        System.setProperty("spring.data.redis.port", valkey.getMappedPort(6379).toString());
    }

    @AfterAll
    static void afterAll() {
        // JUnit runs @AfterAll even when @BeforeAll threw, and create() throws when the version property is missing.
        // Without the guard that failure would surface as a NullPointerException here instead.
        if (valkey != null) {
            valkey.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void removesOnlyObservedRegistrationsAndJobAttemptsInBothMapEncodings(boolean legacy) {
        var codec = legacy ? new Kryo5Codec() : redis.getConfig().getCodec();
        var jobs = redis.<String, BuildJobQueueItem>getMap(DistributedDataSchema.currentKeyFor("processingJobs"), codec);
        var registrations = redis.<String, BuildAgentInformation>getMap(DistributedDataSchema.currentKeyFor("buildAgentInformation"), codec);
        String name = "cleanup-" + UUID.randomUUID();
        var agent = new BuildAgentDTO(name, redissonDistributedDataProvider.getLocalMemberAddress(), name);
        var timing = new JobTimingInfo(ZonedDateTime.now(), ZonedDateTime.now(), null, null, 15);
        var repositories = new RepositoryInfo("repo", RepositoryType.USER, RepositoryType.USER, "assignment", "tests", "solution", new String[] { "auxiliary" }, new String[0]);
        var config = new BuildConfig("./gradlew test", "eclipse-temurin:25", "commit", "commit", "commit", "main", null, null, false, false, List.of(), 0, null, null, null, null);
        var job = new BuildJobQueueItem(name, name, agent, 1, 2, 3, 0, 1, null, repositories, timing, config, null);
        try {
            jobs.put(job.id(), job);
            registrations.put(name, new BuildAgentInformation(agent, 2, 1, List.of(job), null, null, null, 0));
            var observed = data.getDistributedProcessingJobs().get(job.id());
            var replacement = new BuildJobQueueItem(job, agent, 1);
            jobs.put(job.id(), replacement);
            assertThat(data.removeProcessingAttempt(observed)).isFalse();
            assertThat(data.removeProcessingAttempt(data.getDistributedProcessingJobs().get(job.id()))).isTrue();
            assertThat(jobs.containsKey(job.id())).isFalse();
            data.removeBuildAgentRegistration(name, "other-process", false);
            assertThat(registrations.containsKey(name)).isTrue();
            data.removeBuildAgentRegistration(name, agent.memberAddress(), false);
            assertThat(registrations.containsKey(name)).isFalse();
        }
        finally {
            jobs.remove(job.id());
            registrations.remove(name);
        }
    }

    @Override
    protected DistributedDataProvider getDistributedDataProvider() {
        return redissonDistributedDataProvider;
    }
}
