package de.tum.cit.aet.artemis.core.security;

/**
 * Enum defining different rate limit types with their default requests per minute (RPM) values.
 * These values can be overridden through application configuration.
 */
public enum RateLimitType {

    /**
     * Rate limit for unauthenticated authentication endpoints,
     * such as user registration and password reset requests.
     * <p>
     * Default: 5 requests per minute per client.
     */
    ACCOUNT_MANAGEMENT(5),

    /**
     * Rate limit for authenticated login endpoints. Git authentication has its own bucket, {@link #GIT_AUTHENTICATION}.
     * <p>
     * Default: 30 requests per minute per client.
     */
    AUTHENTICATION(30),

    /**
     * Rate limit for the failed password logins of one account, counted per login name and independent of the client address.
     * <p>
     * The limits per client address do not slow down a caller that spreads its attempts over many addresses. Each wrong password spends a token of the bucket of the
     * login name that was tried, and while the bucket is empty further logins for that name are answered with 429 before the password is checked. It is a throttle and not a
     * lock: the bucket refills continuously, so the owner of the account waits a few seconds at most and a sustained series of guesses is held to this rate.
     * Successful logins spend nothing.
     * <p>
     * Default: 10 failed logins per minute per login name, overridable with
     * {@code artemis.rate-limiting.failed-login-requests-per-minute}.
     */
    FAILED_LOGIN(10),

    /**
     * Rate limit for the authentication of git operations over HTTP and SSH: one per clone, fetch or push over HTTP, and one
     * per SSH authentication. Build agents are exempt as described for {@link #BUILD_AGENT_CLONE_TOKEN}.
     * <p>
     * Kept in its own bucket rather than sharing {@link #AUTHENTICATION}. A lecture hall can sit behind one NAT address, and
     * the students there push close to a deadline. With one shared bucket those pushes used up the allowance that the
     * logins of everyone on the same address depend on, so a student who had just pushed could not log in. The limit is
     * not raised, because a separate bucket should not make guessing the credentials of git easier than it was; an installation
     * that serves large rooms raises it deliberately.
     * <p>
     * Default: 30 requests per minute per client, overridable with
     * {@code artemis.rate-limiting.git-authentication-requests-per-minute}.
     */
    GIT_AUTHENTICATION(30),

    /**
     * Rate limit for the unauthenticated login-options lookup that drives the identifier-first login form.
     * <p>
     * Kept in its own bucket rather than sharing {@link #AUTHENTICATION}: the client calls this once per login attempt,
     * immediately before authenticating, so sharing a bucket would halve the budget a real user has for logging in.
     * <p>
     * The endpoint answers whether an identifier belongs to an internal account, so the budget is deliberately no larger
     * than the login budget it precedes. It stays at 30 rather than dropping to {@link #ACCOUNT_MANAGEMENT} levels because
     * a whole campus network can share one source address behind NAT, and this call sits in front of every single login.
     * <p>
     * Default: 30 requests per minute per client.
     */
    LOGIN_OPTIONS(30),

    /**
     * Rate limit for unauthenticated OIDC authorization initialization requests via {@code /oauth2/authorization/**}.
     * <p>
     * Kept in its own bucket to ensure that initiating an OpenID Connect login flow does not exhaust the budget for
     * subsequent {@link #AUTHENTICATION} or independent {@link #LOGIN_OPTIONS} lookups.
     * <p>
     * While the web client requests login options before redirecting, external integrations like the VS Code extension
     * and mobile applications (iOS and Android) bypass that step and hit the OIDC authorization endpoint directly.
     * <p>
     * Every valid request here allocates and stores a pending authorization request in the distributed data provider's
     * {@code oidcAuthorizationRequests} map for 10 minutes, making this endpoint a high-risk target for memory-filling DoS attacks.
     * To protect the cluster's memory without blocking legitimate users—such as an entire campus network initiating an exam
     * simultaneously from behind a single NAT address—this limit is configured to be significantly higher than standard authentication limits.
     * <p>
     * Default: 60 requests per minute per client.
     */
    OIDC_AUTHORIZATION(60),

    /**
     * Rate limit for rendering problem statements and the other Markdown texts of the web app.
     * A page sends all its texts in one request, and a new message or a changed preview needs one more, so the limit
     * leaves room for quick navigation and only bounds abuse from authenticated clients.
     * <p>
     * Default: 300 requests per minute per client.
     */
    PROBLEM_STATEMENT_RENDERING(300),

    /**
     * Rate limit for the build agent clone-token check on the git https path.
     * <p>
     * That check runs ahead of {@link #GIT_AUTHENTICATION} on purpose, because throttling agents would stall every build
     * during an exam peak. Its cheap gates - the {@code bjct-} prefix, a single-key agent lookup and the build agent
     * network allowlist - reject anything that is not a plausible agent credential from an allowed network, but past
     * them it reads the whole distributed processing job map to find the presented token. A caller inside the build
     * agent networks who knows a registered agent name - it is an identifier, shown in the admin UI - could otherwise
     * force that read in a loop with arbitrary passwords, unbounded. This limit bounds it <em>where rate limiting is
     * switched on</em>, which it is unless an operator sets {@code artemis.rate-limiting.enabled} to false. On an installation
     * that switches it off, the cheap gates above are the only bound on reaching the scan.
     * <p>
     * It is a bound on guessing, and sized like one, because two things keep it away from real agents. An address that
     * some build agent is registered at is exempt, which tracks the agents automatically rather than through a
     * hand-maintained list. And only a check that <em>declines</em> spends budget, so an agent whose checks succeed
     * never approaches the limit no matter how many repositories it clones - which matters for an agent with no
     * registration to be exempt by, such as one sharing a JVM with a core node.
     * <p>
     * Default: 30 requests per minute per client, the same order as the other credential-checking limits. Rate limiting
     * is on unless {@code artemis.rate-limiting.enabled} is set to false;
     * {@code artemis.rate-limiting.build-agent-clone-token-requests-per-minute} overrides the default.
     */
    BUILD_AGENT_CLONE_TOKEN(30),

    /**
     * Rate limit for AI pipeline endpoints triggered by search-as-you-type interactions.
     * The Iris answer component uses a 600 ms debounce, giving a theoretical human maximum
     * of ~100 RPM; 120 RPM sits just above that to allow comfortable real-world use
     * while blocking automated abuse.
     * <p>
     * Default: 120 requests per minute per client.
     */
    AI_SEARCH_PIPELINE(120),

    /**
     * Rate limit for the proactive struggle-intervention trigger, which dispatches a Pyris pipeline that need not
     * persist a message, and so can spend an LLM call without touching the message-counted Iris budget.
     * <p>
     * Sized for a shared address, not for one student: the limit is per client address, a lecture hall can sit
     * behind one NAT, and the editor's detector cooldown keeps a real student near one trigger every two minutes.
     * A single abusive student is bounded instead by the admission cooldown, which runs per student, exercise and
     * intent.
     * <p>
     * Default: 300 requests per minute per client, overridable with
     * {@code artemis.rate-limiting.struggle-intervention-requests-per-minute}.
     */
    STRUGGLE_INTERVENTION(300),

    /**
     * Rate limit for the slides-and-videos search behind global search. Each request embeds the query and searches the
     * content index, and the search palette sends one per pause in typing.
     * <p>
     * Sized for a shared address, like {@link #STRUGGLE_INTERVENTION}: the limit is per client address, and a lecture
     * hall can sit behind one NAT.
     * <p>
     * Default: 300 requests per minute per client, overridable with
     * {@code artemis.rate-limiting.content-search-requests-per-minute}.
     */
    CONTENT_SEARCH(300),

    /**
     * Rate limit for the lookup that tells a form whether an email address is allowed by the configured restriction. The registration form
     * and the account settings send one request per pause in typing, so the limit has to be far above the 5 requests per minute of
     * {@link #ACCOUNT_MANAGEMENT}, which would otherwise be used up before the person has even registered.
     * <p>
     * Kept in its own bucket for that reason: a form that checks while typing must never draw down the allowance of registration itself.
     * The endpoint only answers whether an address matches the restriction, which anybody can also find out by trying it in the form. Sized for a shared
     * address, not for one person: the limit is per client address, and a lecture hall or campus network can sit behind one NAT.
     * <p>
     * Default: 300 requests per minute per client, overridable with
     * {@code artemis.rate-limiting.email-address-check-requests-per-minute}.
     */
    EMAIL_ADDRESS_CHECK(300),

    /**
     * Rate limit for the editor-facing fetch of an online resource's metadata. Each request makes the server open an
     * outbound connection to a user-supplied link, so the limit bounds that use of the server as an HTTP client.
     * <p>
     * Kept in its own bucket rather than sharing {@link #AUTHENTICATION}, so that editors previewing links never draw
     * down the allowance that the logins of everyone behind the same address depend on.
     * <p>
     * Default: 30 requests per minute per client, overridable with
     * {@code artemis.rate-limiting.online-resource-fetch-requests-per-minute}.
     */
    ONLINE_RESOURCE_FETCH(30),

    /**
     * Rate limit for client error reports sent by clients that are not authenticated, such as an error on the login page
     * or an error that prevents the application from starting. Reports of authenticated users are not limited by this.
     * <p>
     * Every report writes a log entry, so the limit bounds how fast one address can fill the log. It is sized for a
     * shared address, not for one user: a lecture hall can sit behind one NAT, and the client already drops duplicate
     * reports and caps the reports of a page.
     * <p>
     * Unlike every other type, this limit cannot be switched off: it applies even if {@code artemis.rate-limiting.enabled} is
     * {@code false} or the rate limit feature is toggled off, because the endpoint is open to everybody and an installation
     * that disables rate limiting for its logins must not leave its log open to flooding. Only an address in
     * {@code artemis.rate-limiting.exempt-addresses} is not limited.
     * <p>
     * The limit counts the TCP peer as Tomcat resolved it, and never reads a forwarding header itself, so that a sender cannot choose its own
     * budget. A request that exceeds it is answered with 429 and is not logged above debug level, because a limit that bounds the log must
     * not write a line for every rejection.
     * <p>
     * Default: 60 requests per minute per client, overridable with
     * {@code artemis.rate-limiting.client-error-report-requests-per-minute}.
     */
    CLIENT_ERROR_REPORT(60, true, false),

    /**
     * Rate limit for failed checks of the shared secrets of the external services (Athena, Pyris and the sharing platform)
     * on the endpoints these services call. Only a check that fails spends budget, so a service that presents the right
     * secret is never limited; once the budget is used up, further checks from the same address are refused without
     * comparing the secret.
     * <p>
     * Default: 30 requests per minute per client, overridable with
     * {@code artemis.rate-limiting.service-credential-failure-requests-per-minute}.
     */
    SERVICE_CREDENTIAL_FAILURE(30),

    /**
     * Rate limit for the conversion of a modeling diagram to a PDF document, which starts a conversion that is comparatively expensive.
     * It is counted per signed-in user, so users on one network address do not share it.
     * <p>
     * Default: 10 requests per minute per user, overridable with
     * {@code artemis.rate-limiting.apollon-conversion-requests-per-minute}.
     */
    APOLLON_CONVERSION(10),

    /**
     * Rate limit for joining a batch of a quiz with its password. Every attempt counts, whether the password was right or not.
     * It is counted per signed-in user, so users on one network address do not share it.
     * <p>
     * Default: 10 requests per minute per user, overridable with
     * {@code artemis.rate-limiting.quiz-batch-join-requests-per-minute}.
     */
    QUIZ_BATCH_JOIN(10),

    /**
     * Rate limit for the manual build of a programming exercise participation and for commits of the online code editor, which each time start a build job.
     * It is counted per signed-in user, so users on one network address do not share it.
     * <p>
     * Default: 10 requests per minute per user, overridable with
     * {@code artemis.rate-limiting.programming-build-trigger-requests-per-minute}.
     */
    PROGRAMMING_BUILD_TRIGGER(10),

    /**
     * Rate limit for sending a course request. The number of requests of a user that wait for a decision is capped separately, this limit keeps parallel requests
     * from passing that cap together. It is counted per signed-in user, so users on one network address do not share it.
     * <p>
     * Default: 5 requests per minute per user, overridable with
     * {@code artemis.rate-limiting.course-request-requests-per-minute}.
     */
    COURSE_REQUEST(5),

    /**
     * Rate limit for the re-evaluation of all automatic results of a programming exercise. The request recalculates and saves every latest result of the exercise, so
     * it is heavy, and instructors need it rarely.
     * <p>
     * Counted per user and not per client address, because the request needs a signed-in instructor and many instructors can share one address.
     * <p>
     * Default: 6 requests per minute per user, overridable with
     * {@code artemis.rate-limiting.re-evaluation-requests-per-minute}.
     */
    RE_EVALUATION(6),

    /**
     * Rate limit for the export of an exam summary as a PDF, which reads the whole student exam and renders a document. It is counted per signed-in user, because all students of
     * an exam can share one address when they export their exams at the same time.
     * <p>
     * Default: 10 requests per minute per user, overridable with
     * {@code artemis.rate-limiting.exam-summary-pdf-requests-per-minute}.
     */
    EXAM_SUMMARY_PDF(10);

    private final int defaultRpm;

    private final boolean alwaysEnforced;

    private final boolean rejectionLogged;

    RateLimitType(int defaultRpm) {
        this(defaultRpm, false, true);
    }

    RateLimitType(int defaultRpm, boolean alwaysEnforced, boolean rejectionLogged) {
        this.defaultRpm = defaultRpm;
        this.alwaysEnforced = alwaysEnforced;
        this.rejectionLogged = rejectionLogged;
    }

    /**
     * Whether a request that exceeds the limit is logged as a warning. It is for the limits that guard logins and accounts, where a
     * rejection can be the sign of an attack. A limit that bounds the size of the log itself is not, as that would let the sender fill it.
     *
     * @return {@code true} if every rejection is logged as a warning
     */
    public boolean isRejectionLogged() {
        return rejectionLogged;
    }

    /**
     * Whether the limit is enforced even if rate limiting is switched off globally or toggled off as a feature.
     *
     * @return {@code true} if this limit cannot be disabled
     */
    public boolean isAlwaysEnforced() {
        return alwaysEnforced;
    }

    /**
     * Gets the default requests per minute for this rate limit type.
     *
     * @return the default RPM value
     */
    public int getDefaultRpm() {
        return defaultRpm;
    }
}
