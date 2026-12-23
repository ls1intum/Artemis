package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPush;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;
import de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO;
import de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO.EntryDTO;
import de.tum.cit.aet.artemis.programming.repository.TestRepositoryPushBuildRepository;
import de.tum.cit.aet.artemis.programming.repository.TestRepositoryPushRepository;

/** Observes the existing push and build lifecycle. Missing history must never prevent grading. */
@Service
@Lazy
@Profile(PROFILE_CORE)
public class TestRepositoryPushService {

    private static final Logger log = LoggerFactory.getLogger(TestRepositoryPushService.class);

    private final TestRepositoryPushRepository pushes;

    private final TestRepositoryPushBuildRepository builds;

    public TestRepositoryPushService(TestRepositoryPushRepository pushes, TestRepositoryPushBuildRepository builds) {
        this.pushes = pushes;
        this.builds = builds;
    }

    /** Record one accepted update before trying to start its solution build. */
    @Nullable
    public Long record(TestRepositoryPush push) {
        try {
            // The sandbox serializes processing per exercise and may resume the same generated commit after a failed dispatch.
            // Git resets, in contrast, are separate accepted pushes even if their target revision repeats.
            if (push.getOrigin() == TestRepositoryPush.Origin.SANDBOX) {
                var previous = pushes.findSandboxPush(push.getExercise().getId(), push.getNewSha());
                if (previous.isPresent()) {
                    return previous.get();
                }
            }
            return pushes.save(push).getId();
        }
        catch (RuntimeException ex) {
            log.warn("Could not record an accepted tests repository push", ex);
            return null;
        }
    }

    /** Attach a saved job before it becomes visible to the agent. */
    public void link(TestPushBuildContext context, BuildJob job) {
        try {
            builds.save(new TestRepositoryPushBuild(pushes.getReferenceById(context.pushId()), job, context.submissionId()));
        }
        catch (RuntimeException ex) {
            log.warn("Could not link build job {} to tests push {}", job.getBuildJobId(), context.pushId(), ex);
        }
    }

    /** Resolve a retry or a template follow-up by its source job. The same SHA can have many independent builds. */
    @Nullable
    public TestPushBuildContext context(long exerciseId, String jobId) {
        try {
            return builds.findContext(exerciseId, jobId).orElse(null);
        }
        catch (RuntimeException ex) {
            log.warn("Could not resolve the tests push of build job {}", jobId, ex);
            return null;
        }
    }

    /** Read one page and all of its builds in two queries regardless of the number of pushes. */
    public TestRepositoryPushPageDTO history(long exerciseId, @Nullable Long beforeId, int size) {
        var entries = pushes.findHistory(exerciseId, beforeId, PageRequest.ofSize(size + 1));
        Long next = null;
        if (entries.size() > size) {
            entries = entries.subList(0, size);
            next = entries.getLast().id();
        }
        if (!entries.isEmpty()) {
            var byId = entries.stream().collect(Collectors.toMap(EntryDTO::id, Function.identity()));
            builds.findBuilds(exerciseId, entries.stream().map(EntryDTO::id).toList()).forEach(build -> byId.get(build.pushId()).builds().add(build));
        }
        return new TestRepositoryPushPageDTO(entries, next);
    }
}
