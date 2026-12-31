package de.tum.cit.aet.artemis.core.config;

import java.util.Arrays;
import java.util.Objects;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.AfterThrowing;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import de.tum.cit.aet.artemis.core.exception.RateLimitExceededException;
import de.tum.cit.aet.artemis.localvc.exception.LocalVCAuthException;
import de.tum.cit.aet.artemis.localvc.service.vcs.AbstractVersionControlService;
import de.tum.cit.aet.artemis.programming.exception.BuildOutsideTimeWindowException;

/**
 * Aspect for logging execution of service and repository Spring components.
 * <p>
 * By default, it only runs with the "dev" profile.
 */
@Aspect
public class LoggingAspect {

    private static final Logger log = LoggerFactory.getLogger(LoggingAspect.class);

    private final Environment env;

    public LoggingAspect(Environment env) {
        this.env = env;
    }

    /**
     * Pointcut that matches all repositories, services and Web REST endpoints.
     */
    @Pointcut("within(@org.springframework.stereotype.Repository *)" + " || within(@org.springframework.stereotype.Service *)"
            + " || within(@org.springframework.web.bind.annotation.RestController *)")
    public void springBeanPointcut() {
        // Method is empty as this is just a Pointcut, the implementations are in the advices.
    }

    /**
     * Pointcut that matches all Spring beans in the application's main packages.
     */
    // ToDo: Verify that wildcards work as expected
    @Pointcut("within(de.tum.cit.aet.artemis..*.repository..*)" + " || within(de.tum.cit.aet.artemis..*.service..*)" + " || within(de.tum.cit.aet.artemis..*.web..*)")
    public void applicationPackagePointcut() {
        // Method is empty as this is just a Pointcut, the implementations are in the advices.
    }

    /**
     * Pointcut excluding the services whose arguments or return values are live credentials.
     * <p>
     * {@link #logAround} prints every argument and every return value, so a service that takes or produces a secret
     * would write it into the log of every node running the development profile, from where it spreads to log
     * aggregation and support bundles. The token is deliberately masked in {@code BuildJobQueueItem.toString()} for the
     * same reason; these exclusions close the other ways out, and both are needed:
     * <ul>
     * <li>{@code BuildJobCloneTokenService} mints a build job's clone token and receives the presented one to compare
     * against, so it appears as both a return value and an argument.</li>
     * <li>{@code BuildJobGitService} takes the token as the argument of {@code setCloneTokenForCurrentThread}, which
     * runs once per build job on any node carrying both the core and buildagent profiles - the standard single node
     * development setup, which is exactly where this aspect is active.</li>
     * <li>The {@code Gocast*} integration beans exchange service credentials and short-lived approval credentials.
     * Excluding the complete integration boundary also covers outer service and REST methods whose results contain an
     * approval URL, plus repository methods whose arguments contain approval identifiers.</li>
     * <li>{@code AttachmentVideoUnitPlaylistResource} returns a signed TUM Live playlist as a plain string. The value objects that carry such a playlist
     * through other beans ({@code ResolvedVideo}, {@code TumLivePlaylistLookup} and the Iris lecture DTOs) redact it in {@code toString()} instead.</li>
     * <li>{@code AgentTokenService} receives the secret of an agent token to authenticate it and returns it when a token is created, and
     * {@code AgentTokenResource} returns it in the response.</li>
     * <li>{@code PyrisCallbackTokenService} issues the token Pyris authenticates its callbacks with and receives the
     * presented one to verify, so it appears as both a return value and an argument.</li>
     * <li>{@code InteractiveSlidesTokenService} issues and verifies the token that is the only proof of access to interactive slides, and
     * {@code InteractiveSlidesResource} returns the address that contains it. {@code PublicInteractiveSlidesResource} receives it as a path variable on every request for a
     * file of the slides.</li>
     * </ul>
     */
    @Pointcut("!within(de.tum.cit.aet.artemis.localci.service.BuildJobCloneTokenService)" + " && !within(de.tum.cit.aet.artemis.buildagent.service.BuildJobGitService)"
            + " && !within(de.tum.cit.aet.artemis.videosource.service.Gocast*)" + " && !within(de.tum.cit.aet.artemis.videosource.repository.Gocast*)"
            + " && !within(de.tum.cit.aet.artemis.videosource.web.Gocast*)" + " && !within(de.tum.cit.aet.artemis.videosource.web.open.Gocast*)"
            + " && !within(de.tum.cit.aet.artemis.lecture.web.AttachmentVideoUnitPlaylistResource)" + " && !within(de.tum.cit.aet.artemis.account.service.AgentTokenService)"
            + " && !within(de.tum.cit.aet.artemis.account.web.AgentTokenResource)" + " && !within(de.tum.cit.aet.artemis.iris.service.pyris.PyrisCallbackTokenService)"
            + " && !within(de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesTokenService)" + " && !within(de.tum.cit.aet.artemis.lecture.web.InteractiveSlidesResource)"
            + " && !within(de.tum.cit.aet.artemis.lecture.web.open.PublicInteractiveSlidesResource)")
    public void notACredentialHandlingBean() {
        // Method is empty as this is just a Pointcut, the implementations are in the advices.
    }

    /**
     * Mail arguments include recipients, rendered content and recovery keys, including the content passed through Markdown renderers.
     * Mail services log delivery metadata themselves; their exceptions can also contain addresses echoed by SMTP servers or templates.
     */
    @Pointcut("!within(de.tum.cit.aet.artemis.notification.service.notifications.MailService)"
            + " && !within(de.tum.cit.aet.artemis.notification.service.notifications.MailSendingService)"
            + " && !within(de.tum.cit.aet.artemis.notification.service.notifications.MailRetryQueueService)"
            + " && !within(de.tum.cit.aet.artemis.notification.service.notifications.MarkdownCustomLinkRendererService)"
            + " && !within(de.tum.cit.aet.artemis.notification.service.notifications.MarkdownCustomReferenceRendererService)"
            + " && !within(de.tum.cit.aet.artemis.notification.service.CourseNotificationEmailService)"
            + " && !within(de.tum.cit.aet.artemis.notification.service.TestAccountEmailService)")
    public void notAMailHandlingBean() {
        // Method is empty as this is just a Pointcut, the implementations are in the advices.
    }

    /**
     * Metis, the comprehension check, works on the students' own code and on their answers in nearly all of its beans: the diff returns the changed files of a
     * student's repository, the prompts carry them to a language model, the student check and the rating take the answers, and the dashboard, the review and
     * the export return questions and answers together, as do the repositories that read and write them. At debug level this aspect would write every
     * student's solution and answers into the log, so the module is excluded as a whole. Its failures are still logged, with the failing method and the type
     * of the exception only: a message or a cause can quote the code or the answers as well, for instance when the model endpoint names the input it refused
     * or the database the values of a row it refused. The beans of other modules that it calls are logged as well, so it hands them neither code nor answers:
     * the token usage tracker, for instance, gets the response of the model without its text.
     */
    @Pointcut("!within(de.tum.cit.aet.artemis.metis..*)")
    public void notAMetisBean() {
        // Method is empty as this is just a Pointcut, the implementations are in the advices.
    }

    /** Statements, exams and formula images can disclose unreleased exam content even on a development server. */
    @Pointcut("!within(de.tum.cit.aet.artemis.exercise.service.MathRenderingService)" + " && !within(de.tum.cit.aet.artemis.exercise.service.ProblemStatementRenderingService)"
            + " && !within(de.tum.cit.aet.artemis.exercise.web.ProblemStatementRenderingResource)" + " && !within(de.tum.cit.aet.artemis.exam.service.summary..*)")
    public void notARenderingBean() {
        // Pointcut only.
    }

    /**
     * Advice that logs methods throwing exceptions.
     *
     * @param joinPoint join point for advice.
     * @param e         exception.
     */
    @AfterThrowing(pointcut = "applicationPackagePointcut() && springBeanPointcut() && notAMailHandlingBean() && notAMetisBean() && notARenderingBean()", throwing = "e")
    public void logAfterThrowing(JoinPoint joinPoint, Throwable e) {
        if (AbstractVersionControlService.isReadFullyShortReadOfBlockException(e)) {
            // ignore
            return;
        }

        if (e instanceof RateLimitExceededException) {
            // the answer is a 429 and the limit logs what is worth knowing: logging it again at error level in every layer that it passes
            // would let a sender fill the log, and the error analysis would count the rejections as errors of the server
            return;
        }

        if (e instanceof BuildOutsideTimeWindowException) {
            // ignore, a push outside of the build time window is an expected case that is kept but not built, and would otherwise flood the error log
            return;
        }

        if (e instanceof LocalVCAuthException) {
            if (Objects.equals(e.getMessage(), "No authorization header provided")) {
                // ignore, this is a common case and does not need to be logged
                return;
            }
            else if (e.getMessage() != null && e.getMessage().startsWith("The username has to be")) {
                // ignore, this is a common case and does not need to be logged
                return;
            }
        }

        if (env.acceptsProfiles(Profiles.of(ArtemisConstants.SPRING_PROFILE_DEVELOPMENT))) {
            log.error("Exception in {}.{}() with cause = '{}' and exception = '{}'", joinPoint.getSignature().getDeclaringTypeName(), joinPoint.getSignature().getName(),
                    e.getCause() != null ? e.getCause() : "NULL", e.getMessage(), e);
        }
        else {
            log.error("Exception in {}.{}() with cause = {}", joinPoint.getSignature().getDeclaringTypeName(), joinPoint.getSignature().getName(),
                    e.getCause() != null ? e.getCause() : "NULL");
        }
    }

    /**
     * Keeps the failing mail operation and exception type visible without recording the exception's recipient data.
     *
     * @param joinPoint the failing mail operation
     * @param e         the exception, whose message and cause must not be logged
     */
    @AfterThrowing(pointcut = "applicationPackagePointcut() && springBeanPointcut() && !notAMailHandlingBean()", throwing = "e")
    public void logMailFailure(JoinPoint joinPoint, Throwable e) {
        log.error("Exception in {}.{}() (exception {})", joinPoint.getSignature().getDeclaringTypeName(), joinPoint.getSignature().getName(), e.getClass().getSimpleName());
    }

    /**
     * Keeps the failing Metis operation and the exception type visible without the exception's message and cause, which can quote a student's code or answers.
     *
     * @param joinPoint the failing Metis operation
     * @param e         the exception, whose message and cause must not be logged
     */
    @AfterThrowing(pointcut = "applicationPackagePointcut() && springBeanPointcut() && !notAMetisBean()", throwing = "e")
    public void logMetisFailure(JoinPoint joinPoint, Throwable e) {
        log.error("Exception in {}.{}() (exception {})", joinPoint.getSignature().getDeclaringTypeName(), joinPoint.getSignature().getName(), e.getClass().getSimpleName());
    }

    /**
     * Advice that logs when a method is entered and exited.
     *
     * @param joinPoint join point for advice.
     * @return result.
     * @throws Throwable throws {@link IllegalArgumentException}.
     */
    @Around("applicationPackagePointcut() && springBeanPointcut() && notACredentialHandlingBean() && notAMailHandlingBean() && notAMetisBean() && notARenderingBean()")
    public Object logAround(ProceedingJoinPoint joinPoint) throws Throwable {
        if (log.isDebugEnabled()) {
            log.debug("Enter: {}.{}() with argument[s] = {}", joinPoint.getSignature().getDeclaringTypeName(), joinPoint.getSignature().getName(),
                    Arrays.toString(joinPoint.getArgs()));
        }
        try {
            Object result = joinPoint.proceed();
            if (log.isDebugEnabled()) {
                log.debug("Exit: {}.{}() with result = {}", joinPoint.getSignature().getDeclaringTypeName(), joinPoint.getSignature().getName(), result);
            }
            return result;
        }
        catch (IllegalArgumentException e) {
            log.error("Illegal argument: {} in {}.{}()", Arrays.toString(joinPoint.getArgs()), joinPoint.getSignature().getDeclaringTypeName(), joinPoint.getSignature().getName());
            throw e;
        }
    }
}
