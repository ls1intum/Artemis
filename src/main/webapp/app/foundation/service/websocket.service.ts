import { OnDestroy, Service, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { captureException } from 'app/core/error-reporting/capture-exception';
import { IWatchParams, ReconnectionTimeMode, RxStomp, RxStompConfig, RxStompState, TickerStrategy } from '@stomp/rx-stomp';
import { IMessage } from '@stomp/stompjs';
import { parseJson } from 'app/foundation/util/json.util';
import { gunzipSync, gzipSync, strFromU8, strToU8 } from 'fflate';
import { BehaviorSubject, EMPTY, Observable, Subscription, defer, fromEvent, of, timer } from 'rxjs';
import { distinctUntilChanged, filter, map, mergeMap, share, switchMap } from 'rxjs/operators';

/**
 * Name of the STOMP header that indicates whether a message payload is compressed.
 *
 * This header must be consistent with the corresponding server-side implementation
 * (see {@code GzipMessageConverter.java} on the server).
 */
export const COMPRESSION_HEADER_KEY = 'X-Compressed';

/**
 * STOMP headers used to mark a message as compressed.
 *
 * When this header is present with value `'true'`, the receiver must treat
 * the message body as a Base64-encoded, GZIP-compressed JSON payload.
 */
export const COMPRESSION_HEADER: Record<string, string> = { [COMPRESSION_HEADER_KEY]: 'true' };

/**
 * Delay in milliseconds before emitting non-OPEN connection states to consumers.
 * This grace period allows brief disconnections to recover without triggering UI warnings.
 */
export const CONNECTION_STATE_DELAY_MS = 5000;

/**
 * Builds the absolute URL of the WebSocket endpoint of the server that served the page.
 *
 * The scheme is spelled out as `ws:` or `wss:` matching the protocol of the page. A scheme-relative URL (`//host/...`) is rejected by the
 * `WebSocket` constructor of some browsers, e.g. Safari ("The string did not match the expected pattern").
 *
 * NOTE: 'websocket' appears twice to use STOMP without SockJS.
 *
 * @param location the location of the page
 */
export function buildWebsocketUrl(location: Pick<Location, 'protocol' | 'host'>): string {
    const scheme = location.protocol === 'https:' ? 'wss:' : 'ws:';
    return `${scheme}//${location.host}/websocket/websocket`;
}

/**
 * Public API for the WebSocket service used in Angular components.
 *
 * This abstraction allows components and services to:
 * - establish and tear down a single shared WebSocket/STOMP connection, and
 * - publish and subscribe to STOMP topics (channels).
 *
 * ## Important usage note regarding subscriptions
 *
 * Whenever a component calls {@link IWebsocketService.subscribe}, it **must**
 * eventually unsubscribe from the returned {@link Observable}:
 *
 * - If using the `async` pipe in an Angular template, make sure that the
 *   observable completes or is torn down when the component is destroyed
 *   (e.g. by using `takeUntil(this.destroy$)` or similar).
 * - If subscribing manually via `.subscribe(...)`, always hold on to the
 *   returned `Subscription` and call `subscription.unsubscribe()` in
 *   `ngOnDestroy`.
 *
 * Failing to unsubscribe will keep the underlying STOMP subscription and
 * WebSocket resources alive, even if the component is no longer in use.
 */
export interface IWebsocketService {
    /**
     * Set up the WebSocket/STOMP connection.
     *
     * This initializes an {@link RxStomp} client and connects it to the server.
     * If a client instance already exists, it is deactivated first and then
     * re-created with fresh configuration.
     *
     * Typically, the application calls this once during startup (e.g. in a
     * root service or app initializer). Consumers usually do not need to call
     * this directly, because {@link subscribe} will trigger a lazy connection
     * if none exists yet.
     */
    connect(): void;

    /**
     * Check whether the WebSocket/STOMP connection is currently established.
     *
     * @returns `true` if the connection is active; otherwise, `false`.
     */
    isConnected(): boolean;

    /**
     * Close the WebSocket/STOMP connection.
     *
     * This method:
     * - deactivates the underlying {@link RxStomp} client,
     * - clears the internal reference to it, and
     * - updates the {@link connectionState} to reflect that the connection is
     *   intentionally closed.
     *
     * Use this method for explicit disconnects such as user logout, application
     * shutdown, or when you are sure the application should no longer maintain
     * an active WebSocket connection.
     */
    disconnect(): void;

    /**
     * Send data through the WebSocket/STOMP connection.
     *
     * The payload is JSON-stringified, and if it exceeds 1 KB, it is compressed
     * using GZIP and then Base64-encoded. A compression header
     * {@link COMPRESSION_HEADER} is set accordingly to indicate that the
     * message body is compressed.
     *
     * @typeParam T Type of the payload being sent (typically a DTO or plain object).
     * @param path STOMP destination (topic or queue) to publish to (e.g. `/topic/example`).
     * @param data Data to send through the WebSocket connection.
     *
     * @remarks
     * If the connection is not currently active (see {@link isConnected}),
     * the method does nothing. It will **not** automatically reconnect.
     */
    send<T>(path: string, data: T): void;

    /**
     * Subscribe to a STOMP destination (topic/channel).
     *
     * @typeParam T Expected type of the decoded message payload, after optional decompression and JSON parsing.
     * @param channel STOMP destination to subscribe to (e.g. `/topic/my-channel`).
     * @returns An {@link Observable} that emits messages of type `T` whenever the server sends a message on the given `channel`.
     *
     * @remarks
     * - If `channel` is falsy (empty string, `null`, etc.), {@link EMPTY} is returned.
     * - If there is no active {@link RxStomp} client, {@link connect} is called lazily. If connection setup fails, {@link EMPTY} is returned.
     * - Each subscription to the returned `Observable` creates an underlying STOMP subscription via `RxStomp.watch(...)`. When the observable
     *   subscription is **unsubscribed**, the STOMP subscription is cleaned up automatically by `RxStomp`.
     *
     * ## Responsibility to unsubscribe
     *
     * The **caller** (component/service) is responsible for unsubscribing from the `Observable`. Typical patterns include:
     *
     * ```ts
     * // 1. Manual subscription + teardown
     * private subscription?: Subscription;
     *
     * ngOnInit() {
     *   this.subscription = this.websocketService
     *     .subscribe<MyDto>('/topic/my-channel')
     *     .subscribe((message) => { ... });
     * }
     *
     * ngOnDestroy() {
     *   this.subscription?.unsubscribe();
     * }
     *
     * // 2. Using takeUntil with a destroy$ subject
     * private readonly destroy$ = new Subject<void>();
     *
     * ngOnInit() {
     *   this.websocketService
     *     .subscribe<MyDto>('/topic/my-channel')
     *     .pipe(takeUntil(this.destroy$))
     *     .subscribe((message) => { ... });
     * }
     *
     * ngOnDestroy() {
     *   this.destroy$.next();
     *   this.destroy$.complete();
     * }
     * ```
     *
     * Failing to unsubscribe keeps the WebSocket/STOMP subscription active and may lead to memory leaks and unnecessary server load.
     */
    subscribe<T>(channel: string): Observable<T>;

    /**
     * Observe the current WebSocket connection state.
     *
     * @returns An {@link Observable} of {@link ConnectionState}, emitting whenever the internal connection state changes.
     *
     * @remarks
     * This is useful for components that need to react to connection changes, e.g. showing a "disconnected" banner or blocking certain actions until the connection is established.
     */
    get connectionState(): Observable<ConnectionState>;
}

/**
 * Immutable representation of the WebSocket/STOMP connection state.
 *
 * Instances of this class are emitted by {@link WebsocketService.connectionState} to allow observers to react to:
 * - whether a connection is currently established,
 * - whether there has ever been a successful connection before, and
 * - whether the current disconnected state is intentional or due to an error.
 */
export class ConnectionState {
    /**
     * Indicates whether the WebSocket/STOMP connection is currently active.
     */
    readonly connected: boolean;

    /**
     * Indicates whether a successful connection has been established at least once since service initialization or the last intentional disconnect.
     */
    readonly wasEverConnectedBefore: boolean;

    /**
     * Create a new {@link ConnectionState} instance.
     *
     * @param connected Whether the WebSocket/STOMP connection is currently active.
     * @param wasEverConnectedBefore Whether a successful connection has been established at least once.
     */
    constructor(connected: boolean, wasEverConnectedBefore: boolean) {
        this.connected = connected;
        this.wasEverConnectedBefore = wasEverConnectedBefore;
    }
}

/**
 * WebSocket service managing a single shared STOMP connection.
 *
 * Relation overview:
 *
 * - **Server** &lt;1—1&gt; **STOMP** &lt;1—1&gt; **WebsocketService** &lt;1—n·m&gt; **Angular components** × **channel topics**
 *
 * Responsibilities:
 * - Configure and manage a single {@link RxStomp} client instance.
 * - Expose methods to connect, disconnect, send messages, and subscribe to topics.
 * - Handle optional compression/decompression of message payloads.
 *
 * ## Subscription lifecycle and responsibility
 *
 * Each call to {@link subscribe} returns an {@link Observable} bound to an underlying STOMP subscription created by `RxStomp.watch(...)`.
 *
 * - When the consumer **subscribes** to the observable, the STOMP subscription is created (or reused internally by `RxStomp`).
 * - When the consumer **unsubscribes** from the observable subscription, the STOMP subscription is cleaned up by `RxStomp`.
 *
 * Therefore, any component or service that calls `subscribe` **must** call `unsubscribe` on the observable subscription when it is no longer needed,
 * usually in `ngOnDestroy`. This is essential to:
 *
 * - free client-side resources,
 * - properly unsubscribe from server-side topics, and
 * - prevent memory leaks and unnecessary server traffic.
 */
@Service()
export class WebsocketService implements IWebsocketService, OnDestroy {
    /**
     * Underlying RxStomp client instance managing the STOMP/WebSocket connection. This is lazily created in {@link connect} and cleared in {@link disconnect}.
     */
    private rxStomp?: RxStomp;

    /**
     * Counter for generating unique subscription IDs.
     * @private
     */
    private subscriptionCounter = 0;

    /**
     * One shared, reference-counted observable per STOMP destination.
     *
     * The broker rejects a second subscription to a destination that is already subscribed on the same session, so
     * every destination must be subscribed exactly once no matter how many callers want it. Entries are removed again
     * once the last consumer unsubscribes.
     * @private
     */
    // eslint-disable-next-line @typescript-eslint/no-explicit-any -- the map is keyed by destination and holds streams of different payload types; the cast back to Observable<T> happens in subscribe()
    private readonly sharedChannelObservables = new Map<string, Observable<any>>();

    /**
     * Unique session identifier for this WebSocket connection.
     * @private
     */
    private sessionId = '';

    /**
     * Indicates whether a successful connection has ever been established.
     * @private
     */
    private wasConnectedOnce = false;

    /**
     * Subscription to the RxStomp connection state observable.
     * @private
     */
    private connectionStateSubscription?: Subscription;

    /**
     * Internal {@link BehaviorSubject} holding the current {@link ConnectionState}. Exposed as an observable via {@link connectionState}.
     */
    private readonly connectionStateInternal: BehaviorSubject<ConnectionState>;

    readonly sessionEnded = signal(false);

    /**
     * Creates a new instance of {@link WebsocketService}.
     *
     * The initial connection state is:
     * - `connected = false`
     * - `wasEverConnectedBefore = false`
     */
    constructor() {
        this.connectionStateInternal = new BehaviorSubject<ConnectionState>(new ConnectionState(false, false));
        // The user may have signed in again in another tab, so try once to connect with the new session.
        fromEvent(document, 'visibilitychange')
            .pipe(
                filter(() => document.visibilityState === 'visible' && this.sessionEnded()),
                takeUntilDestroyed(),
            )
            .subscribe(() => this.rxStomp?.activate());
    }

    /**
     * Observable view of the current WebSocket connection state. Consumers can subscribe to this observable to react to connection changes.
     * The observable never completes as long as the service is alive.
     */
    get connectionState(): Observable<ConnectionState> {
        return this.connectionStateInternal.asObservable();
    }

    /**
     * Set up the WebSocket/STOMP connection.
     *
     * This method:
     * 1. Deactivates any existing {@link RxStomp} instance.
     * 2. Constructs a new `RxStomp` client with:
     *    - broker URL based on the current `window.location.host`
     *    - configured heartbeats and reconnect behavior
     *    - native `WebSocket` usage (no SockJS)
     * 3. Registers a connection callback to update {@link connectionStateInternal} when a connection is established.
     * 4. Activates the client.
     *
     * @remarks
     * This method does **not** return a promise or observable for connection completion. Consumers who need to react to connection changes subscribe to {@link connectionState}.
     */
    connect(): void {
        if (this.rxStomp) {
            void this.rxStomp.deactivate();
            this.connectionStateSubscription?.unsubscribe();
            // The cached streams belong to the client being replaced. Handing one of them to a caller after the
            // reconnect would leave it watching a dead client and silently receiving nothing.
            this.sharedChannelObservables.clear();
        }
        this.sessionEnded.set(false);
        const client = new RxStomp();
        const url = buildWebsocketUrl(window.location);
        const config: RxStompConfig = {
            brokerURL: url,
            connectHeaders: {},
            heartbeatOutgoing: 10000, // should be identical to the server settings
            heartbeatIncoming: 10000, // should be identical to the server settings
            reconnectDelay: 500, // initial value is quite small, will be increased by ReconnectionTimeMode.EXPONENTIAL
            reconnectTimeMode: ReconnectionTimeMode.EXPONENTIAL, // wait longer between reconnection attempts up to maxReconnectDelay
            connectionTimeout: 10000, // abort connection attempt after 10 seconds and try again
            maxReconnectDelay: 10000, // maximum delay between reconnection attempts is 10 seconds
            heartbeatStrategy: TickerStrategy.Worker, // use Web Worker for heartbeats so that browser tabs stay connected when in background
            discardWebsocketOnCommFailure: true,
            debug: () => {},
            webSocketFactory: () => {
                const socket = new WebSocket(url, ['v12.stomp']);
                socket.addEventListener('close', ({ code, reason }) => {
                    // A previous connection can finish closing after a new sign-in. Without a session, the server refuses every further attempt.
                    if (this.rxStomp === client && (this.sessionEnded() || (code === 1008 && reason === 'Session ended'))) {
                        this.sessionEnded.set(true);
                        void client.deactivate();
                    }
                });
                return socket;
            },
        };
        this.sessionId = this.generateSecureSessionId();
        this.rxStomp = client;
        client.configure(config);
        this.handleConnectionChanges(client);
        client.activate();
    }

    /**
     * Subscribes to the RxStomp connection state and updates {@link connectionStateInternal}.
     *
     * This method implements a debounce strategy for non-OPEN states to prevent UI flickering
     * caused by brief connection interruptions:
     *
     * - **OPEN state**: Emitted immediately so consumers can enable features right away.
     * - **Non-OPEN states** (CLOSED, CONNECTING, etc.): Delayed by {@link CONNECTION_STATE_DELAY_MS} before emission.
     *   If the connection recovers within this window, the pending emission is cancelled,
     *   and consumers never see the transient disconnected state.
     *
     * This approach avoids showing confusing "connection lost" warnings to users during
     * normal reconnection scenarios (e.g., brief network hiccups, server restarts).
     *
     * @param rxStomp The RxStomp client instance to observe for connection state changes.
     *
     * @remarks
     * This method must be called **before** {@link RxStomp.activate} to ensure all state
     * transitions are captured, including the initial connection attempt.
     */
    private handleConnectionChanges = (rxStomp: RxStomp): void => {
        this.connectionStateSubscription = rxStomp.connectionState$
            .pipe(
                // Prevent duplicate emissions when the state hasn't actually changed
                distinctUntilChanged(),
                // Use switchMap to implement the delay with automatic cancellation:
                // When a new state arrives, any pending timer from the previous state is cancelled
                switchMap((state: RxStompState) => {
                    if (state === RxStompState.OPEN) {
                        // Connection established: emit immediately so the UI can react right away
                        return of(state);
                    } else {
                        // Connection lost or connecting: wait before notifying consumers.
                        // If the connection recovers (state becomes OPEN) within this window,
                        // switchMap will cancel this timer and emit the OPEN state instead,
                        // effectively hiding the transient disconnection from the UI.
                        return timer(CONNECTION_STATE_DELAY_MS).pipe(map(() => state));
                    }
                }),
            )
            .subscribe((state: RxStompState) => {
                // Update the public connection state observable
                this.connectionStateInternal.next(new ConnectionState(state === RxStompState.OPEN, this.wasConnectedOnce));
                // Track if we've ever had a successful connection (used to distinguish
                // "never connected" from "was connected but lost connection")
                if (state === RxStompState.OPEN) {
                    this.sessionEnded.set(false);
                    this.wasConnectedOnce = true;
                }
            });
    };

    /**
     * Generates a cryptographically secure 12-character session ID.
     *
     * The ID is derived from 6 random bytes returned by the browser's `crypto` API.
     * Each byte is encoded as two hexadecimal characters, yielding 2^48 (~2.8e14)
     * possible combinations — making accidental collisions practically impossible.
     *
     * @returns {string} A 12-character, hex-encoded secure session ID.
     */
    private generateSecureSessionId(): string {
        // 6 bytes = 48 bits of entropy → 12 hex characters
        const byteArray = window.crypto.getRandomValues(new Uint8Array(6));
        return Array.from(byteArray, (byte) => byte.toString(16).padStart(2, '0')).join('');
    }

    /**
     * Create a message handler that processes incoming STOMP messages.
     *
     * The returned function:
     * 1. Checks whether the incoming message is marked as compressed via the {@link COMPRESSION_HEADER_KEY}.
     * 2. If compressed, attempts to decode and decompress the payload.
     * 3. Parses the resulting string as JSON into type `T`.
     *
     * @typeParam T Expected type of the parsed message payload.
     * @returns A function that takes an {@link IMessage} and returns a decoded and parsed payload of type `T`.
     *
     * @internal
     */
    private handleIncomingMessage<T>() {
        return (message: IMessage): T => {
            // this code is invoked if a new websocket message was received from the server, we pass the message to the subscriber (e.g. a component who will be notified and can handle the message)
            const isCompressed = message.headers[COMPRESSION_HEADER_KEY] === 'true';
            let payload = message.body;

            if (isCompressed) {
                try {
                    payload = WebsocketService.decodeAndDecompress(payload);
                } catch (error) {
                    captureException(error, { extra: { mechanism: 'websocket-decompression', message: 'Failed to decompress message' } });
                    throw error;
                }
            }
            return WebsocketService.parseJSON<T>(payload);
        };
    }

    /**
     * Compresses a given string payload using GZIP and encodes the compressed data into a Base64 string.
     *
     * <p>This method performs the following steps:
     * <ol>
     *   <li>Compresses the input string using GZIP.</li>
     *   <li>Converts the compressed binary data into a Base64-encoded string.</li>
     * </ol>
     *
     * @param payload The string payload to be compressed and encoded.
     * @returns A Base64-encoded string representing the compressed payload.
     * @throws Error If compression or Base64 encoding fails.
     *
     * @internal
     */
    private static compressAndEncode(payload: string): string {
        const compressedPayload = gzipSync(strToU8(payload));
        // 2. Convert binary data to base64 string
        return window.btoa(
            Array.from(compressedPayload)
                .map((byte) => String.fromCharCode(byte))
                .join(''),
        );
    }

    /**
     * Decodes a Base64-encoded string and decompresses the resulting binary data using GZIP.
     *
     * <p>This method performs the following steps:
     * <ol>
     *   <li>Decodes the Base64-encoded string into binary data.</li>
     *   <li>Decompresses the binary data using GZIP.</li>
     * </ol>
     *
     * @param payload The Base64-encoded string representing compressed data.
     * @returns The decompressed string.
     * @throws Error If decoding or decompression fails.
     *
     * @internal
     */
    private static decodeAndDecompress(payload: string): string {
        // 1. Decode the Base64 string to binary (ArrayBuffer) and convert to Uint8Array
        const binaryData = Uint8Array.from(window.atob(payload), (char) => char.charCodeAt(0));
        // 2. Decompress using fflate
        return strFromU8(gunzipSync(binaryData));
    }

    /**
     * Checks whether the WebSocket/STOMP connection is currently established.
     *
     * @returns `true` if the connection is active; otherwise, `false`.
     */
    public isConnected(): boolean {
        return this.rxStomp?.connected() ?? false;
    }

    /**
     * Close the WebSocket/STOMP connection.
     *
     * This method:
     * - deactivates the underlying {@link RxStomp} client (if any),
     * - clears the internal `rxStomp` reference, and
     * - updates {@link connectionStateInternal} to reflect an intentional disconnect.
     *
     * @remarks
     * This is typically invoked for use cases such as logout or application teardown. After calling this, any further {@link send} or {@link subscribe}
     * calls will behave as if no connection exists. A subsequent call to {@link connect} or a lazy `subscribe` will create a new connection.
     */
    disconnect(): void {
        this.sessionEnded.set(false);
        if (this.rxStomp) {
            // Logout can close the socket before its HTTP response arrives. STOMP cannot send DISCONNECT on a closing socket.
            void this.rxStomp.deactivate({ force: this.rxStomp.stompClient.webSocket?.readyState === WebSocket.CLOSING });
            this.connectionStateSubscription?.unsubscribe();
            this.rxStomp = undefined;
            // we do not want to show a disconnected state if the disconnect was intentional
            this.connectionStateInternal.next(new ConnectionState(false, false));
            this.wasConnectedOnce = false;
            this.sessionId = '';
            this.subscriptionCounter = 0;
            // The connection is gone, so the cached per-destination streams belong to a session that no longer
            // exists and must not be handed to a caller that subscribes after a reconnect.
            this.sharedChannelObservables.clear();
        }
    }

    /**
     * Send data through the WebSocket connection, potentially compressing the payload.
     *
     * Steps:
     * 1. Convert the data into JSON.
     * 2. Compute the payload size.
     * 3. If the payload is larger than 1 KB:
     *    - compress it using GZIP,
     *    - convert it to a Base64 string,
     *    - send it with {@link COMPRESSION_HEADER}.
     * 4. Otherwise, send the uncompressed JSON payload.
     *
     * @typeParam T Type of the payload being sent.
     * @param path STOMP destination (e.g. `/app/some-endpoint`).
     * @param data Data to send through the WebSocket connection.
     *
     * @remarks
     * - If compression fails, the method reports the error and falls back to sending the uncompressed payload.
     * - If the connection is not active, nothing is sent.
     */
    send<T>(path: string, data: T): void {
        if (this.isConnected()) {
            const jsonPayload = JSON.stringify(data);
            const payloadSize = new Blob([jsonPayload]).size; // Measure payload size

            if (payloadSize > 1024) {
                try {
                    const base64StringPayload = WebsocketService.compressAndEncode(jsonPayload);
                    this.rxStomp!.publish({ destination: path, body: base64StringPayload, headers: COMPRESSION_HEADER });
                } catch (error) {
                    captureException(error, { extra: { mechanism: 'websocket-compression', message: 'Failed to compress message' } });
                    // Send uncompressed payload if an error occurs
                    this.rxStomp!.publish({ destination: path, body: jsonPayload, headers: {} });
                }
            } else {
                // Send uncompressed payload
                this.rxStomp!.publish({ destination: path, body: jsonPayload, headers: {} });
            }
        }
    }

    /**
     * Subscribe to a channel and receive decoded message payloads as an observable stream.
     *
     * @typeParam T Expected type of the decoded message payload.
     * @param channel STOMP destination (topic) to subscribe to (e.g. `/topic/example`).
     * @returns An {@link Observable} that emits values of type `T`. Returns
     *          {@link EMPTY} if `channel` is falsy or if a connection cannot
     *          be established.
     *
     * @remarks
     * - Each subscription to the returned observable uses `RxStomp.watch(...)` with specific {@link IWatchParams}, including unique ids to identify the subscription.
     * - When the observable subscription is **unsubscribed**, `RxStomp` will unsubscribe from the corresponding STOMP topic.
     *
     * ## Caller must unsubscribe
     *
     * Components/services that call `subscribe` must ensure they unsubscribe from the observable when it is no longer needed. This is crucial to:
     *
     * - avoid accumulating STOMP subscriptions on the server,
     * - prevent memory leaks,
     * - prevent messages being delivered to components that no longer exist.
     *
     * See the examples in {@link IWebsocketService.subscribe}.
     */
    // eslint-disable-next-line @typescript-eslint/no-explicit-any -- default kept as `any` (not `unknown`) so callers that omit the type argument and pass a callback with a concrete payload type (e.g. notification/course-notification-websocket) stay assignable under strictFunctionTypes; those call sites live outside this module and cannot be re-typed here
    subscribe<T = any>(channel: string): Observable<T> {
        if (!channel) {
            return EMPTY;
        }
        if (!this.rxStomp) {
            this.connect();
        }
        if (!this.rxStomp) {
            return EMPTY;
        }
        const existing = this.sharedChannelObservables.get(channel);
        if (existing) {
            return existing as Observable<T>;
        }
        const rxStomp = this.rxStomp;
        const decode = this.handleIncomingMessage<T>();
        // `share` re-subscribes to its source every time a destination gains its first consumer again, and each of those subscriptions is a new STOMP
        // SUBSCRIBE frame. The server handles the frames of one session concurrently, so the UNSUBSCRIBE of the previous subscription can arrive after the
        // SUBSCRIBE of the next one. With an id that is reused, the broker rejects that SUBSCRIBE as a duplicate and closes the connection. Therefore every
        // actual subscription gets a fresh id, taken when the watch is opened and not once per destination.
        const shared = defer(() => rxStomp.watch(this.createWatchParams(channel))).pipe(
            // Drop a frame that cannot be decoded instead of letting it error the stream. All consumers of a
            // destination share one subscription, so an error would disconnect every one of them (and, because
            // `share` resets on error, silently leave them without a subscription) over a single bad message.
            // The failure itself is still reported inside the decoder.
            mergeMap((message) => {
                try {
                    return of(decode(message));
                } catch {
                    return EMPTY;
                }
            }),
            // One STOMP subscription for all consumers of this destination; it is unsubscribed once the last of
            // them leaves and re-established when a consumer returns.
            share({ resetOnRefCountZero: true }),
        );
        // Kept for the lifetime of the connection rather than dropped when the last consumer leaves. Callers may hold
        // on to the returned observable and resubscribe later (IrisSearchAnswerService does exactly that), and such a
        // resubscription would not put the entry back. A concurrent fresh subscribe() would then open a second watch
        // for a destination that is already subscribed, which is the broker error this cache exists to prevent.
        this.sharedChannelObservables.set(channel, shared);
        return shared;
    }

    /**
     * The parameters of one STOMP subscription to a destination, with an id that no other subscription of this connection has used.
     */
    private createWatchParams(channel: string): IWatchParams {
        return { destination: channel, subHeaders: { id: this.sessionId + '-' + this.subscriptionCounter++ } };
    }

    /**
     * Lifecycle hook of {@link OnDestroy}.
     *
     * Called by Angular when the service is destroyed (e.g. during application teardown).
     * Delegates to {@link disconnect} to cleanly close the WebSocket/STOMP connection.
     */
    ngOnDestroy(): void {
        this.disconnect();
    }

    /**
     * Parses a JSON string into an object of the specified generic type.
     *
     * This method attempts to parse the provided JSON string. If parsing fails,
     * it returns the input string cast to the specified type. This can be useful
     * for handling cases where the response might not always be a valid JSON string.
     *
     * @typeParam T The type of the object to return after parsing.
     * @param response The JSON string to be parsed.
     * @returns The parsed object of the specified type, or the input string cast to the type if parsing fails.
     */
    private static parseJSON<T>(response: string): T {
        try {
            return parseJson<T>(response);
        } catch {
            return response as T;
        }
    }
}
