package de.tum.cit.aet.artemis.iris.service.pyris.job;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ChatJob(String jobId, long courseId, long sessionId, Long entityId, Long traceId, Long userMessageId, Long assistantMessageId, @Nullable IrisChatMode chatMode)
        implements TrackedSessionBasedPyrisJob {

    public ChatJob(String jobId, long courseId, long sessionId, Long entityId, Long traceId, Long userMessageId, Long assistantMessageId) {
        this(jobId, courseId, sessionId, entityId, traceId, userMessageId, assistantMessageId, null);
    }

    @Override
    public boolean canAccess(Course course) {
        return course.getId().equals(courseId);
    }

    @Override
    public boolean canAccess(Exercise exercise) {
        return exercise.getId().equals(entityId);
    }

    @Override
    public ChatJob withUserMessageId(long messageId) {
        return new ChatJob(jobId, courseId, sessionId, entityId, traceId, messageId, assistantMessageId, chatMode);
    }

    @Override
    public ChatJob withAssistantMessageId(long messageId) {
        return new ChatJob(jobId, courseId, sessionId, entityId, traceId, userMessageId, messageId, chatMode);
    }

    @Override
    public ChatJob withTraceId(long traceId) {
        return new ChatJob(jobId, courseId, sessionId, entityId, traceId, userMessageId, assistantMessageId, chatMode);
    }
}
