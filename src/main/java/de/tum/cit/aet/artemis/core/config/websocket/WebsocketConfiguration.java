package de.tum.cit.aet.artemis.core.config.websocket;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.converter.MessageConverter;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.simp.stomp.StompReactorNettyCodec;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.messaging.simp.user.UserDestinationMessageHandler;
import org.springframework.messaging.simp.user.UserDestinationResolver;
import org.springframework.messaging.support.AbstractSubscribableChannel;
import org.springframework.messaging.support.ExecutorSubscribableChannel;
import org.springframework.messaging.tcp.TcpOperations;
import org.springframework.messaging.tcp.reactor.ReactorNettyTcpClient;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.util.Assert;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.DelegatingWebSocketMessageBrokerConfiguration;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.messaging.DefaultSimpUserRegistry;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;
import org.springframework.web.socket.messaging.SessionUnsubscribeEvent;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;
import org.springframework.web.socket.sockjs.transport.handler.WebSocketTransportHandler;
import org.springframework.web.util.WebUtils;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.service.UserSessionService;
import de.tum.cit.aet.artemis.core.config.ArtemisProperties;
import de.tum.cit.aet.artemis.core.config.InetSocketAddressValidator;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.jwt.JWTFilter;
import de.tum.cit.aet.artemis.core.security.jwt.JwtWithSource;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.security.websocket.WebsocketSubscriptionInterceptor;
import de.tum.cit.aet.artemis.core.security.websocket.WebsocketTopicRegistry;
import de.tum.cit.aet.artemis.core.service.WebsocketConnectionService;

@Profile(PROFILE_CORE)
@Configuration
// We cannot make this lazy as the client then fails to subscribe to team participation topics
@Lazy(value = false)
// See https://stackoverflow.com/a/34337731/3802758
public class WebsocketConfiguration extends DelegatingWebSocketMessageBrokerConfiguration {

    private static final Logger log = LoggerFactory.getLogger(WebsocketConfiguration.class);

    public static final String IP_ADDRESS = "IP_ADDRESS";

    /** The attribute of a connection that names the user session whose token opened it. Missing for a token issued before sessions were stored. */
    private static final String USER_SESSION_ID = "USER_SESSION_ID";

    private static final String REVOCATION_VERSION = "REVOCATION_VERSION";

    /**
     * The prefix of the destinations clients send messages to. They are handled by {@code @MessageMapping} methods, which check the permissions of the sender themselves,
     * and never reach the broker, so a client cannot publish to a {@code /topic} destination.
     */
    public static final String APPLICATION_DESTINATION_PREFIX = "/app";

    private final JsonMapper jsonMapper;

    private final TokenProvider tokenProvider;

    private final TaskScheduler messageBrokerTaskScheduler;

    /**
     * Resolved when the first subscription arrives rather than injected: this class is eager, so reaching for the registry directly would pull it and the topic providers
     * with their repositories into the startup graph.
     */
    private final ObjectProvider<WebsocketTopicRegistry> websocketTopicRegistry;

    /** Resolved when the first client connects rather than injected, for the same reason. */
    private final ObjectProvider<UserSessionService> userSessionService;

    /** Resolved when the first client connects rather than injected, for the same reason. */
    private final ObjectProvider<WebsocketConnectionService> websocketConnectionService;

    /**
     * The origin of the pages of Artemis, e.g. {@code https://artemis.tum.de}, derived from {@code server.url}
     */
    private final String serverOrigin;

    /**
     * The additional origins that may call the REST API ({@code jhipster.cors}), e.g. the development server of the client, which may open websockets as well
     */
    private final CorsConfiguration corsConfiguration;

    // Split the addresses by comma
    @Value("#{'${spring.websocket.broker.addresses}'.split(',')}")
    private List<String> brokerAddresses;

    @Value("${spring.websocket.broker.username}")
    private String brokerUsername;

    @Value("${spring.websocket.broker.password}")
    private String brokerPassword;

    public WebsocketConfiguration(JsonMapper jsonMapper, TaskScheduler messageBrokerTaskScheduler, TokenProvider tokenProvider,
            ObjectProvider<WebsocketTopicRegistry> websocketTopicRegistry, ObjectProvider<UserSessionService> userSessionService,
            ObjectProvider<WebsocketConnectionService> websocketConnectionService, @Value("${server.url}") String serverUrl, ArtemisProperties artemisProperties) {
        this.jsonMapper = jsonMapper;
        this.messageBrokerTaskScheduler = messageBrokerTaskScheduler;
        this.tokenProvider = tokenProvider;
        this.websocketTopicRegistry = websocketTopicRegistry;
        this.userSessionService = userSessionService;
        this.websocketConnectionService = websocketConnectionService;
        this.serverOrigin = normalizeOrigin(serverUrl);
        this.corsConfiguration = artemisProperties.getCors();
    }

    @Override
    protected void configureMessageBroker(@NonNull MessageBrokerRegistry config) {
        // Client messages only go to the @MessageMapping handlers. Without a prefix they would also reach the broker, which forwards them to every subscriber.
        config.setApplicationDestinationPrefixes(APPLICATION_DESTINATION_PREFIX);
        // The user registry has to know a subscription before other listeners of the subscribe event ask it, e.g. for the online members of a team
        config.setUserRegistryOrder(Ordered.HIGHEST_PRECEDENCE);
        // Try to create a TCP client that will connect to the message broker (or the message brokers if multiple exists).
        // If tcpClient is null, there is no valid address specified in the config. This could be due to a development setup or a mistake in the config.
        TcpOperations<byte[]> tcpClient = websocketBrokerTcpClientSupplier().get();
        if (tcpClient != null) {
            log.debug("Enabling StompBrokerRelay for WebSocket messages using {}", String.join(", ", brokerAddresses));
            config
                    // Enable the relay for "/topic"
                    .enableStompBrokerRelay("/topic")
                    // Messages that could not be sent to a user (as they are not connected to this server) will be forwarded to "/topic/unresolved-user"
                    .setUserDestinationBroadcast("/topic/unresolved-user")
                    // Information about connected users will be sent to "/topic/user-registry"
                    .setUserRegistryBroadcast("/topic/user-registry")
                    // Set client username and password to the one loaded from the config
                    .setClientLogin(brokerUsername).setClientPasscode(brokerPassword)
                    // Set system username and password to the one loaded from the config
                    .setSystemLogin(brokerUsername).setSystemPasscode(brokerPassword)
                    // Set the same heartbeat as in the client (websocket-service.ts) to detect broken connections
                    .setSystemHeartbeatReceiveInterval(10_000)
                    // Set the same heartbeat as in the client (websocket-service.ts) to detect broken connections
                    .setSystemHeartbeatSendInterval(10_000)
                    // Set the TCP client to the one generated above
                    .setTcpClient(tcpClient)
                    // Use the custom task scheduler for the heartbeat messages
                    .setTaskScheduler(messageBrokerTaskScheduler);
        }
        else {
            log.info("Did NOT enable StompBrokerRelay for WebSocket messages. Use simple integrated broker instead.");

            // @formatter:off
            config.enableSimpleBroker("/topic")
                // Set the same heartbeat as in the client (websocket-service.ts) to detect broken connections
                .setHeartbeatValue(new long[] { 10_000, 10_000 })
                // Use the custom task scheduler for the heartbeat messages
                .setTaskScheduler(messageBrokerTaskScheduler);
            // @formatter:on
        }
    }

    @Override
    protected boolean configureMessageConverters(List<MessageConverter> messageConverters) {
        GzipMessageConverter gzipMessageConverter = new GzipMessageConverter(jsonMapper);
        messageConverters.add(gzipMessageConverter);
        return false;
    }

    /**
     * Registers only authorized subscriptions. With receive ordering enabled, Spring publishes a subscribe event after enqueueing the frame, even if an inbound
     * interceptor rejects it or has not checked it yet. Recheck the declared topic here so consumers can safely use registry membership for authorization and presence.
     * This check runs per subscription, never per editor keystroke.
     *
     * @param order the listener order, before consumers of subscription events
     * @return the local registry, which Spring also uses in its multi-server registry
     */
    @Override
    protected SimpUserRegistry createLocalUserRegistry(@Nullable Integer order) {
        var registry = new DefaultSimpUserRegistry() {

            @Override
            public void onApplicationEvent(ApplicationEvent event) {
                if (event instanceof SessionSubscribeEvent subscription) {
                    // Read the headers in place instead of copying them with StompHeaderAccessor.wrap. Spring publishes this event after it handed the frame to the
                    // inbound channel, so a handler on another thread may still add headers to the very same mutable map, which makes a copy throw a
                    // ConcurrentModificationException. The superclass reads them the same way.
                    MessageHeaders headers = subscription.getMessage().getHeaders();
                    if (SimpMessageHeaderAccessor.getSessionId(headers) == null || SimpMessageHeaderAccessor.getSubscriptionId(headers) == null) {
                        return;
                    }
                    String destination = SimpMessageHeaderAccessor.getDestination(headers);
                    // A rejected reuse of an id must not retain the authorization of an earlier subscription.
                    super.onApplicationEvent(new SessionUnsubscribeEvent(this, subscription.getMessage(), subscription.getUser()));
                    try {
                        if (websocketTopicRegistry.getObject().authorizeSubscription(subscription.getUser(), destination) != WebsocketTopicRegistry.Decision.ALLOWED) {
                            return;
                        }
                    }
                    catch (RuntimeException e) {
                        log.error("Could not authorize the subscription event for {}, rejecting it", destination, e);
                        return;
                    }
                }
                super.onApplicationEvent(event);
            }
        };
        if (order != null) {
            registry.setOrder(order);
        }
        return registry;
    }

    /**
     * Keeps user-destination forwarding synchronous with the inbound handler. Spring 7.0.9 otherwise adds another ordered queue when receive ordering is enabled,
     * reuses a message across user sessions, and drops all but the first delivery once its headers become immutable. The broker channel has no executor, so the
     * inbound ordering already covers forwarding subscriptions to the broker; another queue is unnecessary. The delegating channel only prevents that second queue
     * from being selected and keeps subscriptions on the original, ordered inbound channel.
     */
    @Override
    @Bean
    public UserDestinationMessageHandler userDestinationMessageHandler(AbstractSubscribableChannel clientInboundChannel, AbstractSubscribableChannel clientOutboundChannel,
            AbstractSubscribableChannel brokerChannel, UserDestinationResolver userDestinationResolver) {
        Assert.state(brokerChannel instanceof ExecutorSubscribableChannel channel && channel.getExecutor() == null,
                "User-destination forwarding requires a synchronous broker channel");
        var inboundDelegate = new AbstractSubscribableChannel() {

            @Override
            public boolean subscribe(MessageHandler handler) {
                return clientInboundChannel.subscribe(handler);
            }

            @Override
            public boolean unsubscribe(MessageHandler handler) {
                return clientInboundChannel.unsubscribe(handler);
            }

            @Override
            protected boolean sendInternal(Message<?> message, long timeout) {
                return clientInboundChannel.send(message, timeout);
            }
        };
        return super.userDestinationMessageHandler(inboundDelegate, clientOutboundChannel, brokerChannel, userDestinationResolver);
    }

    /**
     * Create a TCP client that will connect to the broker defined in the config.
     * If multiple brokers are configured, the client will connect to the first one and fail over to the next one in case a broker goes down.
     * If the last broker goes down, the first one is retried.
     * Also see <a href="https://github.com/spring-projects/spring-framework/issues/17057">...</a> and
     * <a href="https://docs.spring.io/spring/docs/current/spring-framework-reference/web.html#websocket-stomp-handle-broker-relay-configure">...</a>
     *
     * @return a TCP client with a round-robin use
     */
    private TcpOperations<byte[]> createTcpClient() {
        final List<InetSocketAddress> brokerAddressList = brokerAddresses.stream().map(InetSocketAddressValidator::getValidAddress).flatMap(Optional::stream).toList();

        // Return null if no valid addresses can be found. This is e.g. due to an invalid config or a development setup without a broker.
        if (brokerAddressList.isEmpty()) {
            return null;
        }

        // === Single broker: always connect to this one ===
        if (brokerAddressList.size() == 1) {
            final InetSocketAddress addr = brokerAddressList.getFirst();
            return new ReactorNettyTcpClient<>(addr.getHostString(), addr.getPort(), new StompReactorNettyCodec());
        }

        // === Multiple brokers: thread-safe round robin ===
        AtomicInteger index = new AtomicInteger(0);

        return new ReactorNettyTcpClient<>(client -> client.remoteAddress(() -> {
            int i = Math.floorMod(index.getAndIncrement(), brokerAddressList.size());
            InetSocketAddress addr = brokerAddressList.get(i);
            log.debug("STOMP relay connecting to broker[{}] {}:{}", i, addr.getHostString(), addr.getPort());
            return addr;
        }), new StompReactorNettyCodec());
    }

    @Bean(name = "websocketBrokerTcpClientSupplier")
    public Supplier<TcpOperations<byte[]>> websocketBrokerTcpClientSupplier() {
        return this::createTcpClient;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Process frames from the same session in order: an editor's SUBSCRIBE must reach the user registry before a subsequent synchronization SEND is checked.
        registry.setPreserveReceiveOrder(true);
        DefaultHandshakeHandler handshakeHandler = defaultHandshakeHandler();
        WebSocketTransportHandler webSocketTransportHandler = new WebSocketTransportHandler(handshakeHandler);
        // @formatter:off
        registry
            // NOTE: clients can connect using sockjs via 'ws://{artemis-url}/websocket' or without sockjs using 'ws://{artemis-url}/websocket/websocket'
            .addEndpoint("/websocket")
            // Only the websocket transport of SockJS is enabled. The origin of its handshakes is checked by httpSessionHandshakeInterceptor, because setInterceptors below
            // replaces the origin check that Spring would add.
            .setAllowedOriginPatterns("*")
            // TODO: in the future, we should deactivate the option to connect with sockjs, because this is not needed any more
            .withSockJS()
            .setTransportHandlers(webSocketTransportHandler)
            .setInterceptors(httpSessionHandshakeInterceptor());
        // @formatter:on
        registry.setErrorHandler(new DroppingAccessDeniedErrorHandler());
    }

    /**
     * Drops a SEND or SUBSCRIBE frame that the frame-level rules in {@link WebsocketSecurityConfiguration} reject, instead of answering with an ERROR frame, which closes
     * the connection. A client that still sends to an old destination, e.g. an open tab from before a deployment, would otherwise lose all its live updates and reconnect
     * over and over. Every other error keeps the default handling.
     */
    private static class DroppingAccessDeniedErrorHandler extends StompSubProtocolErrorHandler {

        @Override
        public @Nullable Message<byte[]> handleClientMessageProcessingError(@Nullable Message<byte[]> clientMessage, @NonNull Throwable exception) {
            StompCommand command = clientMessage != null ? StompHeaderAccessor.wrap(clientMessage).getCommand() : null;
            if ((command == StompCommand.SEND || command == StompCommand.SUBSCRIBE) && isAccessDenied(exception)) {
                log.warn("Dropped a {} frame to {} that the websocket rules do not allow", command, StompHeaderAccessor.wrap(clientMessage).getDestination());
                return null;
            }
            return super.handleClientMessageProcessingError(clientMessage, exception);
        }

        private static boolean isAccessDenied(Throwable exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof AccessDeniedException) {
                    return true;
                }
            }
            return false;
        }
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        // Applies the other configurers first, among them Spring Security's, which authenticates every frame and restricts the message types and destinations a client
        // may use (see WebsocketSecurityConfiguration).
        super.configureClientInboundChannel(registration);
        // Decides which subscriptions are allowed, based on the declared websocket topics (see WebsocketTopic)
        registration.interceptors(new WebsocketSubscriptionInterceptor(websocketTopicRegistry::getObject));
        // Ignores a subscription that a session repeats, which the broker would answer by ending the session. Behind the authorization, so that it only sees allowed ones.
        registration.interceptors(new RepeatedSubscriptionInterceptor());
        registration.taskExecutor(createExecutor("ws-inbound-"));
    }

    @Override
    protected void configureClientOutboundChannel(ChannelRegistration registration) {
        super.configureClientOutboundChannel(registration);
        // The broker relay forwards the CONNECTED frame of the broker, which names the broker and its version
        registration.interceptors(new StompServerHeaderInterceptor());
        registration.taskExecutor(createExecutor("ws-outbound-"));
    }

    /**
     * Creates and configures a thread pool executor for websocket message handling.
     *
     * @param threadNamePrefix the prefix to use for the executor thread names, distinguishing inbound and outbound channels
     * @return a configured {@link ThreadPoolTaskExecutor} ready for websocket channel registration
     */
    public ThreadPoolTaskExecutor createExecutor(String threadNamePrefix) {
        int cores = Runtime.getRuntime().availableProcessors();
        ThreadPoolTaskExecutor exec = new ThreadPoolTaskExecutor();
        exec.setCorePoolSize(cores * 2);
        exec.setMaxPoolSize(cores * 4); // allow short bursts with more threads
        exec.setQueueCapacity(10_000);
        exec.setKeepAliveSeconds(60);
        exec.setThreadNamePrefix(threadNamePrefix);
        exec.initialize();
        return exec;
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setSendTimeLimit(15_000)           // ms – disconnect if we can’t send within 15s
                .setSendBufferSizeLimit(512 * 1024) // bytes – per-session buffer limit
                .setTimeToFirstMessage(20_000);     // give clients 20s to send first frame
        registration.addDecoratorFactory(this::rememberConnections);
    }

    /**
     * Keeps track of the open connections of each user session, so that they can be closed when the session ends.
     */
    private WebSocketHandler rememberConnections(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {

            @Override
            public void afterConnectionEstablished(@NonNull WebSocketSession session) throws Exception {
                if (!(session.getAttributes().get(USER_SESSION_ID) instanceof String userSessionId)) {
                    super.afterConnectionEstablished(session);
                    return;
                }
                var connections = websocketConnectionService.getObject();
                connections.add(userSessionId, session);
                boolean established = false;
                try {
                    // A logout before registration could not close this socket. Recheck only if a notification overlapped the upgrade.
                    if (!Long.valueOf(connections.revocationVersion()).equals(session.getAttributes().get(REVOCATION_VERSION))
                            && !userSessionService.getObject().isActive(userSessionId)) {
                        session.close(WebsocketConnectionService.SESSION_ENDED);
                        return;
                    }
                    super.afterConnectionEstablished(session);
                    established = true;
                }
                finally {
                    if (!established) {
                        connections.remove(userSessionId, session);
                    }
                }
            }

            @Override
            public void afterConnectionClosed(@NonNull WebSocketSession session, @NonNull CloseStatus closeStatus) throws Exception {
                if (session.getAttributes().get(USER_SESSION_ID) instanceof String userSessionId) {
                    websocketConnectionService.getObject().remove(userSessionId, session);
                }
                super.afterConnectionClosed(session, closeStatus);
            }
        };
    }

    /**
     * Checks every websocket handshake before the connection is opened: it has to come from a page of Artemis (see {@link #isAllowedOrigin}) and carry a valid JWT. The
     * interceptor also stores the remote IP address of the client.
     *
     * @return the handshake interceptor
     */
    @Bean
    public HandshakeInterceptor httpSessionHandshakeInterceptor() {
        return new HandshakeInterceptor() {

            @Override
            public boolean beforeHandshake(@NonNull ServerHttpRequest request, @NonNull ServerHttpResponse response, @NonNull WebSocketHandler wsHandler,
                    @NonNull Map<String, Object> attributes) {
                log.debug("beforeHandshake: {}, {}, {}", request, response, wsHandler);
                String origin = request.getHeaders().getOrigin();
                if (!isAllowedOrigin(origin, isSameOrigin(request), serverOrigin, corsConfiguration)) {
                    log.warn("Refused a websocket handshake from the origin {} to {}", origin, request.getURI().getHost());
                    response.setStatusCode(HttpStatus.FORBIDDEN);
                    return false;
                }
                if (request instanceof ServletServerHttpRequest servletRequest) {
                    try {
                        attributes.put(IP_ADDRESS, servletRequest.getRemoteAddress());

                        JwtWithSource jwtWithSource = JWTFilter.extractValidJwt(servletRequest.getServletRequest(), tokenProvider);
                        String userSessionId = jwtWithSource == null ? null : tokenProvider.getSessionId(jwtWithSource.jwt());
                        if (userSessionId != null) {
                            // Subscribe and record the version before the database read, even for the first socket on this node.
                            attributes.put(REVOCATION_VERSION, websocketConnectionService.getObject().revocationVersion());
                        }
                        if (jwtWithSource == null || !userSessionService.getObject().isActive(userSessionId)) {
                            // Answered explicitly, so that a client can tell a missing or ended session from a server problem and stop retrying with the same token.
                            response.setStatusCode(HttpStatus.UNAUTHORIZED);
                            return false;
                        }
                        if (userSessionId != null) {
                            attributes.put(USER_SESSION_ID, userSessionId);
                        }
                        return true;
                    }
                    catch (IllegalArgumentException e) {
                        response.setStatusCode(HttpStatusCode.valueOf(400));
                        return false;
                    }
                }
                return false;
            }

            @Override
            public void afterHandshake(@NonNull ServerHttpRequest request, @NonNull ServerHttpResponse response, @NonNull WebSocketHandler wsHandler, Exception exception) {
                log.debug("afterHandshake: {}, {}, {}", request, response, wsHandler);
                if (exception != null) {
                    log.warn("Exception occurred in WS.afterHandshake", exception);
                }
            }
        };
    }

    /**
     * Returns whether a page with the given origin may open a websocket connection. A browser attaches the session cookie of Artemis to a websocket that any page opens and
     * names the page in the {@code Origin} header, so only pages of Artemis itself are accepted:
     * <ul>
     * <li>no origin: clients that are not browsers, like the mobile apps and the VS Code extension, send none</li>
     * <li>the same origin as the handshake request, i.e. the same scheme, host and port. Behind a reverse proxy, this relies on the {@code Host} and
     * {@code X-Forwarded-Proto} headers it forwards, as the nginx configuration of Artemis does.</li>
     * <li>the origin of {@code server.url}, for a proxy whose forwarded headers are not used</li>
     * <li>an origin that may call the REST API ({@code jhipster.cors}), e.g. the development server of the client</li>
     * </ul>
     *
     * @param origin            the {@code Origin} header of the handshake, if any
     * @param sameOrigin        whether the origin is the origin of the handshake request itself
     * @param serverOrigin      the origin of {@code server.url}
     * @param corsConfiguration the origins that may call the REST API
     * @return whether the handshake may continue
     */
    static boolean isAllowedOrigin(@Nullable String origin, boolean sameOrigin, String serverOrigin, CorsConfiguration corsConfiguration) {
        if (origin == null || sameOrigin) {
            return true;
        }
        if (!serverOrigin.isEmpty() && serverOrigin.equals(normalizeOrigin(origin))) {
            return true;
        }
        return corsConfiguration.checkOrigin(origin) != null;
    }

    /**
     * Returns whether the {@code Origin} header names the origin of the request itself. An origin that cannot be parsed, e.g. {@code https://[}, is another origin.
     */
    private static boolean isSameOrigin(ServerHttpRequest request) {
        try {
            return WebUtils.isSameOrigin(request);
        }
        catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Normalizes a URL to the origin a browser would send for it: lower-case scheme and host, and no default port.
     *
     * @param url the URL, e.g. {@code https://Artemis.tum.de:443/}
     * @return the origin, e.g. {@code https://artemis.tum.de}, or an empty string if the URL has no scheme and host
     */
    public static String normalizeOrigin(@Nullable String url) {
        try {
            URI uri = new URI(url == null ? "" : url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return "";
            }
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            boolean defaultPort = port == -1 || (port == 443 && "https".equals(scheme)) || (port == 80 && "http".equals(scheme));
            return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (defaultPort ? "" : ":" + port);
        }
        catch (URISyntaxException e) {
            return "";
        }
    }

    private DefaultHandshakeHandler defaultHandshakeHandler() {
        return new DefaultHandshakeHandler() {

            @Override
            protected Principal determineUser(@NonNull ServerHttpRequest request, @NonNull WebSocketHandler wsHandler, @NonNull Map<String, Object> attributes) {
                Principal principal = request.getPrincipal();
                log.debug("determineUser: {}", principal);
                if (principal == null) {
                    Collection<SimpleGrantedAuthority> authorities = new ArrayList<>();
                    authorities.add(new SimpleGrantedAuthority(Role.ANONYMOUS.getAuthority()));
                    principal = new AnonymousAuthenticationToken("WebsocketConfiguration", "anonymous", authorities);
                }
                return principal;
            }
        };
    }
}
