package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class WorkerGenerationPolicyTest {

    @Test
    void aProviderCooldownDoesNotBlockAnotherProviderOrOutliveItsDeadline() {
        var policy = new WorkerGenerationPolicy(mock());
        var deadline = Instant.now().plusSeconds(120);
        policy.cooldown().startCooldown("first", deadline);
        assertThat(policy.cooldown().cooldownUntil("first")).isEqualTo(deadline);
        assertThat(policy.cooldown().cooldownUntil("second")).isNull();

        policy.cooldown().startCooldown("first", Instant.EPOCH);
        assertThat(policy.cooldown().cooldownUntil("first")).isNull();
        policy.cooldown().startCooldown("second", deadline);
        assertThat(policy.cooldown().cooldownUntil("second")).isEqualTo(deadline);
        assertThat(policy.cooldown().cooldownUntil("first")).isNull();
    }
}
