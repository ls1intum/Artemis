import { HttpContext } from '@angular/common/http';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import {
    Component,
    DestroyRef,
    ElementRef,
    Injector,
    OnDestroy,
    ViewEncapsulation,
    afterNextRender,
    afterRenderEffect,
    computed,
    effect,
    inject,
    input,
    output,
    signal,
    untracked,
    viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { LectureUnitDirective } from 'app/lecture/overview/course-lectures/lecture-unit/lecture-unit.directive';
import { AttachmentVideoUnit } from 'app/lecture/shared/entities/lecture-unit/attachmentVideoUnit.model';
import { LectureUnitComponent } from 'app/lecture/overview/course-lectures/lecture-unit/lecture-unit.component';
import { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { LectureExerciseSessionService } from 'app/lecture/shared/playback/lecture-exercise-session.service';
import { PlaybackSample, WatchHistory } from 'app/lecture/shared/playback/watch-history';
import { LecturePlaybackApi } from 'app/openapi/api/lecture-playback-api';
import { parseVideoUrl } from 'app/lecture/manage/lecture-units/attachment-video-unit-form/video-url-parser';
import { VideoPlayerComponent } from 'app/lecture/shared/video-player/video-player.component';
import { YouTubePlayerComponent } from 'app/lecture/shared/youtube-player/youtube-player.component';
import { PdfViewerComponent } from 'app/lecture/shared/pdf-viewer/pdf-viewer.component';
import { LectureTranscriptionService } from 'app/lecture/manage/services/lecture-transcription.service';
import { AttachmentVideoUnitService } from 'app/lecture/manage/lecture-units/services/attachment-video-unit.service';
import { faDownload } from '@fortawesome/free-solid-svg-icons/faDownload';
import { faFile } from '@fortawesome/free-solid-svg-icons/faFile';
import { faFileArchive } from '@fortawesome/free-solid-svg-icons/faFileArchive';
import { faFileCode } from '@fortawesome/free-solid-svg-icons/faFileCode';
import { faFileCsv } from '@fortawesome/free-solid-svg-icons/faFileCsv';
import { faFileExcel } from '@fortawesome/free-solid-svg-icons/faFileExcel';
import { faFileImage } from '@fortawesome/free-solid-svg-icons/faFileImage';
import { faFileLines } from '@fortawesome/free-solid-svg-icons/faFileLines';
import { faFilePdf } from '@fortawesome/free-solid-svg-icons/faFilePdf';
import { faFilePen } from '@fortawesome/free-solid-svg-icons/faFilePen';
import { faFilePowerpoint } from '@fortawesome/free-solid-svg-icons/faFilePowerpoint';
import { faFileVideo } from '@fortawesome/free-solid-svg-icons/faFileVideo';
import { faFileWord } from '@fortawesome/free-solid-svg-icons/faFileWord';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { addPublicFilePrefix } from 'app/app.constants';
import { SafeResourceUrlPipe } from 'app/foundation/pipes/safe-resource-url.pipe';
import { FileService } from 'app/foundation/service/file.service';
import { ScienceService } from 'app/foundation/science/science.service';
import { ScienceEventType } from 'app/openapi/model/science-event-type';
import { TranscriptSegment } from 'app/lecture/shared/models/transcript-segment.model';
import { Subscription } from 'rxjs';
import { map } from 'rxjs/operators';
import { LectureChatbotComponent } from 'app/iris/overview/lecture-chatbot/lecture-chatbot.component';
import { IrisCourseSettingsWithRateLimitDTO } from 'app/iris/shared/entities/settings/iris-course-settings.model';
import { IrisCombinedViewContextDTO, IrisSlidesContextDTO, IrisVideoContextDTO, LectureContextsProvider } from 'app/iris/shared/entities/iris-message-context-dto.model';
import { IrisChatService } from 'app/iris/overview/services/iris-chat.service';
import { IrisPointOut, formatTimestamp } from 'app/iris/shared/entities/iris-point-out.model';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateService } from '@ngx-translate/core';
import { Theme, ThemeService } from 'app/core/theme/shared/theme.service';
import { LectureUnitFullscreenLayoutComponent } from 'app/lecture/shared/lecture-unit-fullscreen-layout/lecture-unit-fullscreen-layout.component';
import { FormsModule } from '@angular/forms';
import { LectureDeepLink } from 'app/lecture/overview/course-lectures/lecture-deep-link.model';
import { isPdfAttachment } from 'app/lecture/overview/course-lectures/attachment-pdf.util';

type SplitSizes = [number, number];

/** Tolerance the video player applies when matching a position to a transcript segment; mirrored where we have to
 * anticipate which segment a player will report for a timestamp. */
const SEGMENT_BOUNDARY_TOLERANCE = 0.3;

/** Sentinel in {@link Attachment.displayPageNumbers} meaning the slide has no detected display page number. */
const UNDETECTED_DISPLAY_PAGE_NUMBER = -1;

@Component({
    selector: 'jhi-attachment-video-unit',
    host: { '[class.lecture-player-active]': 'inPlayback()' },
    imports: [
        TumAetUiButtonDirective,
        TumAetUiMessageComponent,
        TumAetUiProgressSpinnerComponent,
        TumAetUiToggleSwitchComponent,
        NgTemplateOutlet,
        LectureUnitComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        TranslateDirective,
        SafeResourceUrlPipe,
        VideoPlayerComponent,
        YouTubePlayerComponent,
        PdfViewerComponent,
        LectureChatbotComponent,
        FaIconComponent,
        LectureUnitFullscreenLayoutComponent,
        FormsModule,
    ],
    templateUrl: './attachment-video-unit.component.html',
    styleUrl: './attachment-video-unit.component.css',
    encapsulation: ViewEncapsulation.None,
})
export class AttachmentVideoUnitComponent extends LectureUnitDirective<AttachmentVideoUnit> implements OnDestroy {
    private readonly destroyRef = inject(DestroyRef);
    private readonly hostElement = inject(ElementRef<HTMLElement>);
    private readonly fileService = inject(FileService);
    private readonly scienceService = inject(ScienceService);
    private readonly attachmentVideoUnitService = inject(AttachmentVideoUnitService);
    private readonly lectureTranscriptionService = inject(LectureTranscriptionService);
    private readonly injector = inject(Injector);
    private readonly translateService = inject(TranslateService);
    private readonly themeService = inject(ThemeService);
    private readonly chatService = inject(IrisChatService);
    private readonly playbackApi = inject(LecturePlaybackApi);
    private readonly exerciseSession = inject(LectureExerciseSessionService);

    protected readonly faDownload = faDownload;
    protected readonly faXmark = faXmark;

    irisSettings = input<IrisCourseSettingsWithRateLimitDTO | undefined>(undefined);
    contextsProvider = input<LectureContextsProvider | undefined>(undefined); // For collecting context from visible units

    readonly lectureUnitCard = viewChild(LectureUnitComponent);
    readonly fullscreenLayout = viewChild(LectureUnitFullscreenLayoutComponent);
    readonly videoPlayer = viewChild(VideoPlayerComponent);
    readonly youtubePlayer = viewChild(YouTubePlayerComponent);
    readonly pdfViewer = viewChild(PdfViewerComponent);

    readonly transcriptSegments = signal<TranscriptSegment[]>([]);
    readonly playlistUrl = signal<string | undefined>(undefined);
    readonly isLoading = signal<boolean>(false);

    readonly rawVideoSource = computed(() => this.lectureUnit()?.videoSource ?? null);
    readonly youtubeVideoId = computed(() => {
        const unit = this.lectureUnit();
        // Competency links contain the original URL but no pre-resolved YouTube id.
        const source = this.playbackContext() ? parseVideoUrl(unit.videoSource) : undefined;
        return unit.youtubeVideoId ?? (source?.provider === 'youtube' ? source.id : null);
    });
    /**
     * Whether the rendered video player reported that it cannot play. Exactly one player is ever rendered, so one
     * latch describes both: it puts the YouTube player on its iframe fallback, and in either case it ends the wait
     * for a seekable player, so a point-out is answered right away instead of sitting out the server-side ack
     * timeout. It belongs to the player instance and is therefore cleared whenever that one goes.
     */
    readonly playerFailed = signal(false);

    // For iframe fallback: YouTube watch/share URLs cannot be framed, so we
    // construct a privacy-enhanced embed URL from the video ID when available.
    readonly iframeFallbackUrl = computed(() => {
        const id = this.youtubeVideoId();
        if (id) {
            return `https://www.youtube-nocookie.com/embed/${id}`;
        }
        return this.rawVideoSource();
    });

    private readonly pdfFullscreenState = signal<boolean>(false);
    readonly hasPdfFullscreen = this.pdfFullscreenState.asReadonly();

    private readonly fullscreenState = signal<boolean>(false);
    readonly isFullscreen = this.fullscreenState.asReadonly();

    // Split panel sizes (percentage values)
    readonly defaultVerticalSplitSizes: SplitSizes = [66.67, 33.33]; // [content, iris]
    readonly defaultHorizontalSplitSizes: SplitSizes = [50, 50]; // [video, pdf]
    private readonly verticalSplitSizesState = signal<SplitSizes>(this.defaultVerticalSplitSizes);
    private readonly horizontalSplitSizesState = signal<SplitSizes>(this.defaultHorizontalSplitSizes);
    readonly minVerticalSplitSizes: SplitSizes = [220, 220];
    readonly minHorizontalSplitSizes: SplitSizes = [140, 140];

    readonly verticalSplitSizes = this.verticalSplitSizesState.asReadonly();
    readonly horizontalSplitSizes = this.horizontalSplitSizesState.asReadonly();

    readonly pdfUrl = signal<string | undefined>(undefined);
    readonly isPdfLoading = signal<boolean>(false);
    readonly pdfLoadError = signal<boolean>(false);
    readonly synchronizeVideoAndSlides = signal(false);
    private readonly isBlobLoadInProgress = signal<boolean>(false);
    private blobLoadSubscription?: Subscription;
    private pendingPdfTargetPage?: number;
    private isApplyingVideoSeek = false;
    private loadGeneration = 0;

    /** Latches the one-off combined-view opening a deep link asks for, so a closed view stays closed. */
    private hasOpenedCombinedViewFromDeepLink = false;
    private combinedViewDeepLink?: LectureDeepLink;

    // A point-out navigation target waiting to be applied once the combined view is open and the
    // relevant viewer (PDF / video) has rendered. Applied (and cleared) by an effect in the constructor.
    private readonly pendingPointOut = signal<IrisPointOut | undefined>(undefined);

    // The position a point-out turned synchronization off for, ready to be named in the notice that explains the
    // switched-off toggle. The page is the number printed on the slide, so the notice agrees with the chip in the chat.
    private readonly syncDisabledByPointOutState = signal<{ page: number; time: string } | undefined>(undefined);
    readonly syncDisabledByPointOut = this.syncDisabledByPointOutState.asReadonly();

    readonly targetTimestamp = computed(() => this.matchedDeepLink()?.timestamp);
    readonly targetPdfPage = computed(() => this.matchedDeepLink()?.page);

    // The positions the student had reached when the combined view and the split layout swapped, which recreated the video player and the PDF viewer.
    private readonly resumeVideoTimestamp = signal<number | undefined>(undefined);
    private readonly resumePdfPage = signal<number | undefined>(undefined);
    readonly playbackContext = input<'competency' | 'learningPath' | 'inline'>();
    readonly coverageChange = output<boolean>();
    protected readonly embeddedHistory = signal<WatchHistory | undefined>(undefined);
    protected readonly loadingHistory = signal(false);
    protected readonly historyUnavailable = signal(false);
    private readonly history = computed(() => this.playback()?.entry(this.lectureUnit().id)?.history ?? this.embeddedHistory());
    readonly videoInitialTimestamp = computed(() => {
        // Re-evaluate the cursor after a card reopens, even when it kept the same history through a failed save.
        if (this.loadingHistory()) {
            return undefined;
        }
        if (this.inPlayback() && this.playback()?.startFromBeginning()) {
            return 0;
        }
        const history = this.history();
        // A checkpoint response must not seek the live player back to the last saved cursor.
        return this.resumeVideoTimestamp() ?? this.targetTimestamp() ?? (this.matchedDeepLink() ? undefined : untracked(() => history?.resumeAt()));
    });
    readonly slidesVisible = computed(() => !this.inPlayback() || !this.hasRenderableVideo() || !!this.playback()?.slides());
    readonly playOnLoad = computed(() => this.inPlayback() && !!this.playback()?.playOnLoad());
    readonly pdfInitialPage = computed(() => this.resumePdfPage() ?? this.targetPdfPage());

    readonly showPdfSpinner = computed(() => this.isPdfLoading() && !!this.pdfUrl() && !this.pdfLoadError());

    readonly hasTranscript = computed(() => this.transcriptSegments().length > 0);
    readonly hasSyncCapableVideo = computed(() => (!!this.playlistUrl() || !!this.youtubeVideoId()) && !this.playerFailed());
    readonly synchronizationState = computed(() => this.computeSynchronizationState());
    readonly synchronizationAvailable = computed(() => this.synchronizationState().available);

    /** A unit that only embeds a video link may carry an attachment without a file, which leaves nothing to download. */
    readonly hasDownloadableFile = computed(() => !!this.getAttachmentLink());

    readonly hasPdf = computed(() => this.hasAttachment() && isPdfAttachment(this.lectureUnit().attachment));

    readonly hasRenderableVideo = computed(() => !!this.rawVideoSource() || !!this.youtubeVideoId());

    readonly hasFullscreenContent = computed(
        () => (this.hasRenderableVideo() || this.hasPdf()) && (this.shouldShowIrisSidebarInFullscreen() || !!this.playback()?.entry(this.lectureUnit().id)),
    );

    readonly lectureId = computed(() => this.lectureUnit().lecture?.id);

    readonly isCollapsed = computed(() => {
        const card = this.lectureUnitCard();
        return card ? card.isCollapsed() : true;
    });

    readonly showIrisSidebar = computed(() => this.isFullscreen() && this.shouldShowIrisSidebarInFullscreen());

    readonly verticalSplitConfig = computed(() => ({
        sizes: this.verticalSplitSizes(),
        minSizes: this.minVerticalSplitSizes,
        defaultSizes: this.defaultVerticalSplitSizes,
    }));

    readonly horizontalSplitConfig = computed(() => ({
        enabled: this.isFullscreen() && this.hasRenderableVideo() && this.hasPdf(),
        sizes: this.horizontalSplitSizes(),
        minSizes: this.minHorizontalSplitSizes,
        defaultSizes: this.defaultHorizontalSplitSizes,
    }));

    readonly fullscreenAriaLabel = computed(() => {
        if (!this.isFullscreen()) {
            return undefined;
        }
        const unitName = this.lectureUnit().name ?? this.translateService.instant('artemisApp.lectureUnit.lectureUnit');
        return this.translateService.instant('artemisApp.lectureUnit.fullscreenView', { title: unitName });
    });

    readonly irisSidebarAriaLabel = computed(() => {
        return this.isFullscreen() ? this.translateService.instant('artemisApp.lectureUnit.irisSidebarLabel') : undefined;
    });

    readonly closeFullscreenAriaLabel = computed(() => {
        return this.isFullscreen() ? this.translateService.instant('artemisApp.lectureUnit.closeFullscreen') : undefined;
    });

    readonly contextProvider = computed(() => ({
        getCurrentPdfPage: () => {
            const viewer = this.pdfViewer();
            return viewer ? viewer.currentPageSignal() : undefined;
        },
        getCurrentVideoTimestamp: () => this.activePlayer()?.getCurrentTime(),
        hasVideoBeenPlayed: () => this.activePlayer()?.hasBeenPlayed() ?? false,
    }));

    readonly ownContextsProvider = computed<LectureContextsProvider>(() => ({
        getVisibleContexts: () => {
            if (this.isCollapsed()) {
                return [];
            }

            const unitId = this.lectureUnit()?.id;
            if (!unitId) {
                return [];
            }

            // In the combined view, the slide and video context are nested on the combined view
            // context instead of being sent as separate top-level entries.
            const provider = this.contextProvider();
            const pdfPage = provider.getCurrentPdfPage?.();
            const videoTimestamp = provider.getCurrentVideoTimestamp?.();
            const hasVideoBeenPlayed = provider.hasVideoBeenPlayed?.() ?? false;

            const slides: IrisSlidesContextDTO | undefined = pdfPage != null ? { type: 'slides', lectureUnitId: unitId, page: pdfPage } : undefined;
            // Only include the video context if the video has been played (not just showing thumbnail)
            const video: IrisVideoContextDTO | undefined =
                videoTimestamp != null && hasVideoBeenPlayed ? { type: 'video', lectureUnitId: unitId, timestamp: videoTimestamp } : undefined;

            // The combined view only carries meaningful context when a slide or video is present.
            if (!slides && !video) {
                return [];
            }

            const combinedViewContext: IrisCombinedViewContextDTO = {
                type: 'combinedView',
                slides,
                video,
            };

            return [combinedViewContext];
        },
    }));

    constructor() {
        super();

        // A path shows one unit at a time. Resolve coverage even if the student changes its checkmark before expanding it.
        effect(() => {
            if (this.playbackContext() === 'learningPath') {
                untracked(() => this.loadEmbeddedHistory());
            }
        });

        // Reset the fallback latch whenever the lecture unit changes (panel reopen, new
        // unit selected). Without this, one transient YouTube init failure sticks this
        // component instance on iframe fallback for its whole lifetime.
        effect(() => {
            const id = this.lectureUnit()?.id;
            // read id to create the dependency; then schedule reset
            void id;
            untracked(() => this.playerFailed.set(false));
        });

        // A deep link asking for the combined view opens it as soon as there is something to show. The content is
        // still being resolved when this unit is first built, so the effect waits for it rather than giving up.
        // It fires once: the student closing the view again must not be overruled by it reopening on the next run.
        effect(() => {
            const deepLink = this.matchedDeepLink();
            if (deepLink !== this.combinedViewDeepLink) {
                this.combinedViewDeepLink = deepLink;
                this.hasOpenedCombinedViewFromDeepLink = false;
            }
            if (!deepLink?.combined) {
                return;
            }
            if (this.hasOpenedCombinedViewFromDeepLink || !this.hasFullscreenContent()) {
                return;
            }
            this.hasOpenedCombinedViewFromDeepLink = true;
            untracked(() => this.openFullscreen());
        });

        // Update dark-mode class based on theme
        effect(() => {
            this.hostElement.nativeElement.classList.toggle('dark-mode', this.themeService.currentTheme() === Theme.DARK);
        });

        effect(() => {
            if (!this.synchronizationAvailable() && this.synchronizeVideoAndSlides()) {
                this.synchronizeVideoAndSlides.set(false);
                this.clearSynchronizationTargets();
            }
        });

        effect(() => {
            const deepLink = this.matchedDeepLink();
            if (deepLink) {
                untracked(() => this.applyDeepLink(deepLink));
            }
        });

        // Iris points the student to a position in the combined view, either pushed by the server while the
        // pipeline waits or raised by a marker click in the chat history.
        this.chatService.pointOut$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((pointOut) => this.handlePointOut(pointOut));

        // Apply a pending point-out target once the combined view is open and the viewer it needs has rendered, or
        // drop it once that viewer turns out not to be coming. Reading the viewChild signals here re-runs this effect
        // as they become available.
        // Opening the combined layout recreates its viewers. Apply only after rendering, when viewChild
        // points at the active viewer rather than the inline viewer that is about to be destroyed.
        afterRenderEffect(() => {
            const pointOut = this.pendingPointOut();
            // A marker click opens the combined view first, so isFullscreen() is still false on the initial
            // run here and the target simply stays pending until the view (and its viewer) is up.
            if (!pointOut || (!this.isFullscreen() && !this.inPlayback())) {
                return;
            }
            // Give up as soon as the viewer this target needs is known not to be coming. Without this the wait below
            // never ends, so nobody would answer and a waiting pipeline would sit out its full ack timeout. Evaluating
            // it here rather than in handlePointOut is what makes it safe: the effect re-runs as the viewers settle,
            // so a target is only dropped once "not there yet" has turned into "not coming".
            if (this.isPointOutUnreachable(pointOut)) {
                untracked(() => {
                    this.acknowledgeAsDropped(pointOut);
                    this.pendingPointOut.set(undefined);
                });
                return;
            }
            // A rendered viewer whose document is still loading reports 0 pages and would reject every target, so wait
            // for the page count as well — otherwise a perfectly valid point-out would be reported as not applied. Once
            // the count is known, an invalid target can be rejected immediately, while a valid target waits for its DOM
            // element so goToPage can actually scroll it. Reading canGoToPage here makes the effect re-run when the
            // viewChildren signal changes.
            const pdfViewer = this.pdfViewer();
            const pdfPageCount = pdfViewer?.getTotalPages() ?? 0;
            const pdfReady =
                pointOut.page == undefined ||
                (pdfPageCount > 0 && (!Number.isInteger(pointOut.page) || pointOut.page < 1 || pointOut.page > pdfPageCount || (pdfViewer?.canGoToPage(pointOut.page) ?? false)));
            // Same for whichever video player is rendered: a seek is only judgeable once the player exists *and* knows
            // how long the video is — before that it accepts a target past the end and reports it back unchanged, so
            // acknowledging then would claim a jump the later clamp undoes. Reading the signal here re-runs this
            // effect once it flips, and a video that never gets there is dropped by isPointOutUnreachable instead.
            const videoReady = pointOut.timestamp == undefined || (this.activePlayer()?.isSeekable() ?? false);
            if (!pdfReady || !videoReady) {
                return;
            }
            untracked(() => {
                const applied = this.applyPointOut(pointOut);
                // Acknowledge a waiting pipeline only now — once the view has really moved — so Iris learns
                // "applied" for the actual navigation, not merely because the combined view was open.
                if (pointOut.correlationId) {
                    this.chatService.sendCommandAck(pointOut.correlationId, applied);
                }
                this.pendingPointOut.set(undefined);
            });
        });
    }

    private applyDeepLink(deepLink: LectureDeepLink): void {
        // A new target takes precedence over the position the viewers resumed from, but only for what it names: a changed start time of a live player would
        // cue its video again and stop it, so a link to a page leaves the resumed time alone.
        if (deepLink.timestamp !== undefined) {
            this.resumeVideoTimestamp.set(undefined);
        }
        if (deepLink.page !== undefined) {
            this.resumePdfPage.set(undefined);
        }
        const pdfViewer = this.pdfViewer();
        const pageShownBefore = pdfViewer?.getCurrentPage();

        if (deepLink.timestamp !== undefined) {
            this.activePlayer()?.seekTo(deepLink.timestamp, false);
        }

        if (deepLink.page === undefined || !pdfViewer) {
            return;
        }

        // The viewer reports a page only when it changes, and that report is what makes synchronization move the video.
        // A request for the page already shown therefore reports nothing: the view still has to return to the top of the
        // page, and the video to the start of its slide, which the student may have played or scrolled past.
        const isCurrentPage = pdfViewer.getCurrentPage() === deepLink.page;
        if (isCurrentPage && pageShownBefore !== deepLink.page) {
            // Seeking the video has already synchronized the view to this page.
            return;
        }

        // A page-only request lets synchronization seek the video; an explicit timestamp must take precedence. There is
        // no report to wait for on the current page, and a target left waiting would swallow the next real change.
        this.pendingPdfTargetPage = deepLink.timestamp !== undefined && !isCurrentPage ? deepLink.page : undefined;
        const moved = pdfViewer.goToPage(deepLink.page);
        if (!moved) {
            this.pendingPdfTargetPage = undefined;
        } else if (isCurrentPage && deepLink.timestamp === undefined) {
            this.synchronizeVideoToPdfPage(deepLink.page);
        }
    }

    /**
     * Handles a point-out targeting this unit; requests for other units are ignored (the matching unit, or the
     * server-side timeout, handles them). If the combined view is closed, a marker click (forceOpen) opens it
     * first, while a server-pushed point-out is acknowledged straight away as not applied. The actual page jump
     * / video seek is deferred to the pendingPointOut effect, which waits until the relevant viewer is ready and then
     * acknowledges the outcome that viewer reported — or drops the target once that viewer turns out not to be coming.
     * @param pointOut the requested navigation target
     */
    private handlePointOut(pointOut: IrisPointOut): void {
        if (pointOut.lectureUnitId !== this.lectureUnit()?.id) {
            return;
        }
        if (this.inPlayback() && pointOut.page !== undefined && !this.slidesVisible()) {
            if (!pointOut.forceOpen) {
                this.acknowledgeAsDropped(pointOut);
                return;
            }
            this.playback()?.slides.set(true);
        }
        if (!this.isFullscreen() && !this.inPlayback()) {
            // A marker click opens the view first, but only where there is one to open: openFullscreen is a no-op
            // without fullscreen content, and a target stored regardless would wait for a view that never comes.
            // Nothing would clear it either — the drop on close runs on the close transition, which a view that
            // never opened never makes — so it would sit there and jump some later, unrelated reopen.
            if (!pointOut.forceOpen || !this.hasFullscreenContent()) {
                this.acknowledgeAsDropped(pointOut);
                return;
            }
            this.openFullscreen();
        }
        this.acknowledgeAsDropped(this.pendingPointOut());
        this.pendingPointOut.set(pointOut);
    }

    /**
     * Moves the viewers to a point-out's position, with both viewers ready.
     *
     * A point-out naming only a page (or only a timestamp) leaves the other pane to synchronization on purpose —
     * the video following Iris to the slide it named is what the toggle is for. A point-out naming both is applied
     * as given, and where that contradicts synchronization the toggle gives way first, so the seek cannot drag the
     * PDF back off the page Iris named.
     *
     * @param pointOut the navigation target to apply
     * @return whether the view really moved to it. Iris proposes the page, so it can name one the deck does not
     *         have (a slide's printed number rather than its index, say), which must be reported back as not
     *         applied: an unconditional success would leave Iris claiming a jump that never happened and put a
     *         dead point-out chip into the chat history.
     */
    private applyPointOut(pointOut: IrisPointOut): boolean {
        const page = pointOut.page;
        const timestamp = pointOut.timestamp;

        // All or nothing. Both targets are checked before either viewer or the toggle is touched, because a
        // point-out that moved only one of its two panes is worse than one that moved neither: it is reported as not
        // applied and gets no marker, so nothing in the chat leads back to the half-position the student is left in,
        // and Iris' answer describes a place they are not.
        if (!this.canApplyPointOut(page, timestamp)) {
            return false;
        }

        // A point-out supersedes the explanation left by an earlier one, whether or not it disables the toggle again.
        this.syncDisabledByPointOutState.set(undefined);
        if (page != undefined && timestamp != undefined && this.contradictsSynchronization(page, timestamp)) {
            this.synchronizeVideoAndSlides.set(false);
            this.clearSynchronizationTargets();
            this.syncDisabledByPointOutState.set({ page: pointOut.displayPage ?? page, time: formatTimestamp(timestamp) });
        }

        let applied = true;
        if (page != undefined) {
            applied = this.pdfViewer()?.goToPage(page) ?? false;
        }
        if (timestamp != undefined) {
            // The player reports whether it moved to the requested position; a refused or dropped seek is not a
            // navigation.
            applied = (this.activePlayer()?.seekTo(timestamp, false) ?? false) && applied;
        }
        return applied;
    }

    /** Whether every target a point-out names would be taken, each viewer answering for its own without moving. */
    private canApplyPointOut(page: number | undefined, timestamp: number | undefined): boolean {
        if (page != undefined && !(this.pdfViewer()?.canGoToPage(page) ?? false)) {
            return false;
        }
        return timestamp == undefined || (this.activePlayer()?.canSeekTo(timestamp) ?? false);
    }

    /**
     * Whether a point-out asks for a position the two panes cannot hold while synchronized — the page it names is
     * not the one synchronization pairs with the slide its timestamp falls on. Left switched on, the toggle would
     * undo the point-out: the student's next scroll or the video playing on would snap one pane away from where
     * Iris pointed them, which reads as a glitch. So the point-out wins and the toggle is switched off, honestly
     * showing the mismatch and leaving it to the student to re-synchronize.
     *
     * That Iris contradicts synchronization does not make Iris wrong: synchronization pairs a slide with the
     * *first* transcript segment mentioning it and rests on the slide detection in the transcript, which makes it
     * the weaker of the two statements.
     *
     * @param page the slide page the point-out asks for
     * @param timestamp the video position the point-out asks for
     * @return whether synchronization has to give way for them
     */
    private contradictsSynchronization(page: number, timestamp: number): boolean {
        if (!this.synchronizeVideoAndSlides()) {
            return false;
        }
        // Each player resolves a timestamp to a segment itself, and at a shared boundary the two disagree: the video
        // player takes the earlier segment (it allows a 0.3s tolerance), the YouTube player the later one. Since Iris
        // tends to name exactly such boundary timestamps, every segment either of them could land on has to map back
        // to the page Iris named — judging by one player's rule would let the other's echo drag the PDF off it.
        const candidates = this.transcriptSegments().filter(
            (segment) => timestamp >= (segment.startTime ?? Infinity) - SEGMENT_BOUNDARY_TOLERANCE && timestamp <= (segment.endTime ?? -Infinity) + SEGMENT_BOUNDARY_TOLERANCE,
        );
        const pdfPages = this.synchronizationState().displayedPageNumberToPdfPage;
        // No segment at all, or a slide with no page of its own, has no synchronization partner either, so it is
        // just as little a position the toggle can hold.
        return candidates.length === 0 || candidates.some((segment) => segment.slideNumber == undefined || pdfPages.get(segment.slideNumber) !== page);
    }

    /**
     * Whether the viewer a point-out needs can no longer appear in this combined view, which makes its target
     * unreachable for good. Only settled facts count here — "still loading" is not an answer, since the effect that
     * asks re-runs once it becomes one, and giving up early would report a perfectly good point-out as not applied.
     *
     * Slides: the unit either has no PDF at all, or its PDF failed to load, in which case the viewer is replaced by an
     * error message for as long as the view stays open. That the URL has not arrived yet is not decisive.
     *
     * Video: only a seekable player can hold a timestamp, and anything else falls back to a bare iframe, which cannot.
     * The conditions below mirror the template's, since a player that is never rendered can never be seeked either:
     * the video player needs a resolved playlist, the YouTube player the video id; neither needs a transcript. Without
     * either the unit ends in the iframe — waiting on it would block until the server-side ack timeout, which is the
     * very thing this method exists to prevent. A player that did render but reported failure counts the same way: it
     * will never state a length, so the effect's wait for a seekable player would otherwise never end.
     *
     * The playlist is only known once the loading flag has cleared, so its absence counts only after that.
     * @param pointOut the pending navigation target
     * @return whether it can be given up on
     */
    private isPointOutUnreachable(pointOut: IrisPointOut): boolean {
        if (pointOut.expiresAt != undefined && Date.now() >= pointOut.expiresAt) {
            return true;
        }
        if (pointOut.page != undefined && (!this.hasPdf() || this.pdfLoadError())) {
            return true;
        }
        if (pointOut.timestamp != undefined && this.playerFailed()) {
            return true;
        }
        // A rendered player on an unbounded stream has no length to place a position in and never will, so the wait
        // for seekability below could not end there either.
        if (pointOut.timestamp != undefined && this.videoPlayer()?.isUnbounded()) {
            return true;
        }
        const hasSeekableVideo = (!!this.playlistUrl() || !!this.youtubeVideoId()) && !this.playerFailed();
        return pointOut.timestamp != undefined && !this.isLoading() && !hasSeekableVideo;
    }

    /**
     * Acknowledges a pending point-out that is being dropped as not applied. The client knows at that moment that the
     * target will never be reached, so reporting it right away releases a waiting Iris pipeline instead of making it
     * sit out the server-side ack timeout. Marker clicks carry no correlation id and have nobody waiting on them.
     * @param pointOut the point-out being dropped, if any
     */
    private acknowledgeAsDropped(pointOut: IrisPointOut | undefined): void {
        if (pointOut?.correlationId) {
            this.chatService.sendCommandAck(pointOut.correlationId, false);
        }
    }

    protected onPdfLoadError(event: { pdfUrl: string }): void {
        const failedUrl = event.pdfUrl;
        const activePdfUrl = this.pdfUrl();

        if (!failedUrl || !activePdfUrl || failedUrl !== activePdfUrl) {
            return;
        }

        if (activePdfUrl?.startsWith('blob:')) {
            this.revokePdfUrl();
            this.pdfUrl.set(undefined);
            this.pdfLoadError.set(true);
            this.isPdfLoading.set(false);
            return;
        }

        if (this.isBlobLoadInProgress()) {
            return;
        }

        if (failedUrl !== this.getVersionedAttachmentLink()) {
            return;
        }

        this.loadPdfAsBlob();
    }

    protected onPdfPageRendered(event: { pdfUrl: string }): void {
        const loadedUrl = event.pdfUrl;
        const activePdfUrl = this.pdfUrl();

        if (!loadedUrl || !activePdfUrl || loadedUrl !== activePdfUrl) {
            return;
        }

        this.isPdfLoading.set(false);
    }

    protected handleFullscreen(): void {
        const id = this.lectureUnit().id;
        if (id && this.playback()?.entry(id)) {
            this.playback()?.start(id, false, false);
        } else {
            this.openFullscreen();
        }
    }

    protected onPlaybackSample(event: PlaybackSample): void {
        const playback = this.playback();
        const id = this.lectureUnit().id;
        if (event.state === 'play' && (this.playbackContext() || this.isFullscreen())) {
            this.exerciseSession.select(this.courseId());
        }
        if (this.playbackContext() || !playback || !id) {
            this.embeddedHistory()?.sample(event);
            return;
        }
        // A citation opens the combined viewer without starting the lecture sequence.
        if (this.isFullscreen()) {
            this.history()?.sample(event);
            return;
        }
        if (event.state === 'play' && !this.inPlayback()) {
            playback.start(id, false, false);
        }
        if (!this.inPlayback()) {
            return;
        }
        // The responsive layout recreates the player when it switches between panels and tabs.
        if (event.state === 'play' || event.state === 'pause' || event.state === 'end') {
            playback.playOnLoad.set(event.state === 'play');
        }
        if (event.state === 'play' || event.state === 'seek') {
            playback.replaying();
        }
        if (this.history()?.sample(event)) {
            playback.finish(id);
        }
    }

    protected reloadHistory(): void {
        this.loadEmbeddedHistory(this.playbackContext() === 'learningPath' ? undefined : this.loadGeneration);
    }

    /** Competency cards load on expansion. A learning path loads its selected unit once. */
    private loadEmbeddedHistory(generation?: number): void {
        const { id, lecture } = this.lectureUnit();
        const lectureId = lecture?.id;
        if (!this.playbackContext() || !lectureId || !id || !this.hasRenderableVideo()) {
            return;
        }
        this.loadingHistory.set(true);
        this.playbackApi
            .getLecturePlayback(lectureId, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) })
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (data) => {
                    if (generation !== undefined && generation !== this.loadGeneration) {
                        return;
                    }
                    if (this.historyUnavailable()) {
                        // A student can start watching before Refresh succeeds. Keep the current position in that case.
                        const position = this.activePlayer()?.getCurrentTime();
                        if (position) {
                            this.resumeVideoTimestamp.set(position);
                        }
                        this.historyUnavailable.set(false);
                    }
                    const entry = data.units.find((row) => row.unitId === id);
                    const existing = this.embeddedHistory();
                    if (entry?.mediaRevision && existing?.mediaRevision === entry.mediaRevision) {
                        // A collapsed card can still own an in-flight save or unsent intervals after an outage.
                        existing.refresh(entry.progress);
                        if (existing.failed()) {
                            existing.flush();
                        }
                    } else if (entry?.mediaRevision) {
                        const history = new WatchHistory(this.playbackApi, lectureId, id, entry.mediaRevision, entry.progress, (complete) => {
                            if (!this.destroyRef.destroyed && this.embeddedHistory() === history) {
                                this.coverageChange.emit(complete);
                            }
                        });
                        this.embeddedHistory.set(history);
                        if (this.playbackContext() === 'learningPath') {
                            this.coverageChange.emit(!!entry.progress && entry.progress.watchedSeconds === entry.progress.duration);
                        }
                    } else {
                        this.embeddedHistory.set(undefined);
                    }
                    this.loadingHistory.set(false);
                },
                error: () => {
                    if (generation === undefined || generation === this.loadGeneration) {
                        this.historyUnavailable.set(true);
                        this.loadingHistory.set(false);
                    }
                },
            });
    }

    override toggleCollapse(isCollapsed: boolean): void {
        super.toggleCollapse(isCollapsed);
        const loadGeneration = ++this.loadGeneration;

        if (!isCollapsed) {
            this.scienceService.logEvent(ScienceEventType.LectureOpenUnit, this.lectureUnit().id);

            if (this.playbackContext() === 'competency' || this.playbackContext() === 'inline') {
                this.loadEmbeddedHistory(loadGeneration);
            } else if (this.playbackContext() === 'learningPath' && !this.loadingHistory()) {
                if (this.embeddedHistory()) {
                    this.resumeVideoTimestamp.set(this.embeddedHistory()?.resumeAt());
                } else {
                    this.loadEmbeddedHistory();
                }
            }
            // reset stale state
            this.transcriptSegments.set([]);
            this.playlistUrl.set(undefined);
            this.isLoading.set(true);

            const src = this.lectureUnit().videoSource;

            if (!src) {
                this.isLoading.set(false);
                if (this.hasPdf()) {
                    this.loadPdf();
                }
                return;
            }

            // For YouTube sources, fetch transcript directly (no playlist URL needed)
            if (this.youtubeVideoId()) {
                this.fetchTranscript(loadGeneration);
                this.isLoading.set(false);
                if (this.hasPdf()) {
                    this.loadPdf();
                }
                return;
            }

            // Try to resolve a .m3u8 playlist URL from the server, through the course's TUM.Live connection where there is one
            this.attachmentVideoUnitService
                .getPlaylistUrl(this.lectureUnit().id!)
                .pipe(takeUntilDestroyed(this.destroyRef))
                .subscribe({
                    next: (resolvedUrl) => {
                        if (loadGeneration !== this.loadGeneration) {
                            return;
                        }
                        if (resolvedUrl) {
                            this.playlistUrl.set(resolvedUrl);
                            this.fetchTranscript(loadGeneration);
                        }
                        this.isLoading.set(false);
                    },
                    error: () => {
                        if (loadGeneration !== this.loadGeneration) {
                            return;
                        }
                        // Failed to resolve playlist URL, will fall back to iframe
                        this.playlistUrl.set(undefined);
                        this.isLoading.set(false);
                    },
                });
            if (this.hasPdf()) {
                this.loadPdf();
            }
        } else {
            this.embeddedHistory()?.flush();
            if (this.playbackContext() !== 'learningPath') {
                this.loadingHistory.set(false);
            }
            // The latch describes the player instance being torn down here, so it must not outlive it — reopening the
            // unit builds a fresh one, and a stale failure would make every later point-out for this unit be given up
            // on as unreachable.
            this.playerFailed.set(false);
            this.cancelPdfLoad();
            this.isPdfLoading.set(false);
            this.clearPdfState();
            this.synchronizeVideoAndSlides.set(false);
            this.clearSynchronizationTargets();
            // The viewers that were started from these positions are gone, so the next ones start from the deep link again.
            this.resumeVideoTimestamp.set(undefined);
            this.resumePdfPage.set(undefined);
        }
    }

    private fetchTranscript(loadGeneration = this.loadGeneration): void {
        const id = this.lectureUnit().id;
        if (id === undefined) {
            this.transcriptSegments.set([]);
            return;
        }

        this.lectureTranscriptionService
            .getTranscription(id)
            .pipe(
                map((transcription) => transcription?.segments?.filter((segment): segment is TranscriptSegment => this.isValidTranscriptSegment(segment)) ?? []),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (segments) => {
                    if (loadGeneration !== this.loadGeneration) {
                        return;
                    }
                    this.transcriptSegments.set(segments);
                },
                error: () => {
                    if (loadGeneration !== this.loadGeneration) {
                        return;
                    }
                    // Failed to fetch transcript, video player will work without it
                    this.transcriptSegments.set([]);
                },
            });
    }

    private isValidTranscriptSegment(segment: Partial<TranscriptSegment> | undefined): segment is TranscriptSegment {
        return !!segment && segment.startTime != null && segment.endTime != null && segment.text != null;
    }

    /** Loads PDF via direct URL for streaming and HTTP caching. Falls back to blob on error. */
    private loadPdf(): void {
        this.isPdfLoading.set(true);
        this.pdfLoadError.set(false);

        const link = this.getVersionedAttachmentLink();

        if (!link) {
            this.pdfLoadError.set(true);
            this.isPdfLoading.set(false);
            return;
        }

        this.pdfUrl.set(link);
    }

    private loadPdfAsBlob(): void {
        this.cancelPdfLoad();
        this.isPdfLoading.set(true);
        this.isBlobLoadInProgress.set(true);

        const link = this.getVersionedAttachmentLink();
        if (!link) {
            this.pdfLoadError.set(true);
            this.isPdfLoading.set(false);
            this.isBlobLoadInProgress.set(false);
            return;
        }

        this.blobLoadSubscription = this.fileService
            .getBlobFromUrl(link)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (blob) => {
                    this.revokePdfUrl();
                    this.pdfUrl.set(URL.createObjectURL(blob));
                    this.pdfLoadError.set(false);
                    this.isBlobLoadInProgress.set(false);
                    this.blobLoadSubscription = undefined;
                },
                error: () => {
                    this.pdfUrl.set(undefined);
                    this.pdfLoadError.set(true);
                    this.isPdfLoading.set(false);
                    this.isBlobLoadInProgress.set(false);
                    this.blobLoadSubscription = undefined;
                },
            });
    }

    ngOnDestroy(): void {
        if (this.isFullscreen() || this.playbackContext()) {
            this.history()?.flush();
        }
        if (this.inPlayback()) {
            // Start over applies to the first player only. A remount should use the current cursor.
            this.playback()?.startFromBeginning.set(false);
        }
        this.cancelPdfLoad();
        this.revokePdfUrl();
    }

    /**
     * Opens the lecture unit in fullscreen.
     * If the card is collapsed, it is expanded first so the fullscreen content can render.
     */
    openFullscreen(): void {
        if (!this.hasFullscreenContent()) {
            return;
        }

        const card = this.lectureUnitCard();
        const layout = this.fullscreenLayout();

        if (!layout) {
            return;
        }

        // Auto-expand if collapsed
        if (card && card.isCollapsed()) {
            card.toggleCollapse();
            afterNextRender(
                () => {
                    // Re-check state before opening to prevent desync if user closed/re-toggled
                    if (layout && this.hasFullscreenContent() && card && !card.isCollapsed()) {
                        layout.open();
                    }
                },
                { injector: this.injector },
            );
        } else {
            layout.open();
        }
    }

    protected onVerticalSplitSizesChange(sizes: SplitSizes): void {
        this.verticalSplitSizesState.set(sizes);
    }

    protected onHorizontalSplitSizesChange(sizes: SplitSizes): void {
        this.horizontalSplitSizesState.set(sizes);
    }

    protected onFullscreenChange(isFullscreen: boolean): void {
        // The viewers still exist here: they are destroyed by the change detection that follows the layout switch.
        this.rememberMediaPositions();
        this.fullscreenState.set(isFullscreen);
        if (!isFullscreen) {
            this.history()?.flush();
            // The view was closed before a point-out could be applied, so its target is now unreachable.
            // Dropping it here (on the close transition, not on the closed state, which a marker click starts
            // out in) keeps it from being applied on a later, unrelated reopen.
            this.acknowledgeAsDropped(this.pendingPointOut());
            this.pendingPointOut.set(undefined);
            // The toggle it explains goes away with the view; a later reopen starts without a stale explanation.
            this.syncDisabledByPointOutState.set(undefined);
        }
    }

    /**
     * Fullscreen switches a unit with a video and a PDF between the combined view and the split layout, and each layout
     * creates its own video player and PDF viewer. The recreated ones start where the student stopped.
     */
    private rememberMediaPositions(): void {
        if (!this.hasRenderableVideo() || !this.hasPdf()) {
            return;
        }
        // A viewer or player that has not reached its start position yet reports the first page or time 0, which must not replace the target of a deep link that is still pending.
        const pdfViewer = this.pdfViewer();
        const player = this.activePlayer();
        const page = pdfViewer && pdfViewer.getTotalPages() > 0 ? pdfViewer.getCurrentPage() : undefined;
        const timestamp = player?.isSeekable() ? player.getCurrentTime() : undefined;
        this.resumePdfPage.set(page ?? this.pdfInitialPage());
        this.resumeVideoTimestamp.set(timestamp ?? this.videoInitialTimestamp());
        // The new viewer reports the page it starts on, which must not move the video away from where it resumes. It reports nothing for the first page.
        this.pendingPdfTargetPage = page !== undefined && page > 1 ? page : undefined;
    }

    protected onSynchronizationToggleChange(enabled: boolean): void {
        // The student is deciding about the toggle themselves, so the explanation for its state has served its purpose.
        this.syncDisabledByPointOutState.set(undefined);
        if (!enabled || !this.synchronizationAvailable()) {
            this.synchronizeVideoAndSlides.set(false);
            this.clearSynchronizationTargets();
            return;
        }

        this.synchronizeVideoAndSlides.set(true);
        this.synchronizeCurrentState();
    }

    protected onPdfCurrentPageChange(page: number): void {
        if (this.pendingPdfTargetPage === page) {
            this.pendingPdfTargetPage = undefined;
            return;
        }

        this.synchronizeVideoToPdfPage(page);
    }

    /** Moves the video to the start of the slide the given PDF page shows, while slides and video are synchronized. */
    private synchronizeVideoToPdfPage(page: number): void {
        if (!this.synchronizeVideoAndSlides()) {
            return;
        }

        const displayedPageNumber = this.synchronizationState().pdfPageToDisplayedPageNumber.get(page);
        if (displayedPageNumber === undefined) {
            return;
        }

        this.seekVideoToDisplayedPageNumber(displayedPageNumber);
    }

    protected onVideoSlideNumberChange(slideNumber: number | undefined): void {
        if (slideNumber === undefined) {
            return;
        }

        // A sync-initiated seek re-emits the active slide synchronously (both players call
        // updateCurrentSegment from within seekTo). Ignore that echo regardless of which slide it
        // resolved to, otherwise our own seek would drag the PDF back — see seekVideoToDisplayedPageNumber.
        if (this.isApplyingVideoSeek) {
            return;
        }

        if (!this.synchronizeVideoAndSlides()) {
            return;
        }

        const targetPdfPage = this.synchronizationState().displayedPageNumberToPdfPage.get(slideNumber);
        if (targetPdfPage === undefined || this.pdfViewer()?.getCurrentPage() === targetPdfPage) {
            return;
        }

        this.pendingPdfTargetPage = targetPdfPage;
        this.pdfViewer()?.goToPage(targetPdfPage);
    }

    private shouldShowIrisSidebarInFullscreen(): boolean {
        const settings = this.irisSettings();
        const lecId = this.lectureId();
        const isTutorial = this.lectureUnit().lecture?.isTutorialLecture;
        return !!settings?.settings?.enabled && lecId !== undefined && !isTutorial;
    }

    /**
     * Closes fullscreen.
     */
    closeFullscreen(): void {
        this.fullscreenLayout()?.close();
    }

    private cancelPdfLoad(): void {
        this.blobLoadSubscription?.unsubscribe();
        this.blobLoadSubscription = undefined;
        this.isBlobLoadInProgress.set(false);
    }

    private clearPdfState(): void {
        this.revokePdfUrl();
        this.pdfUrl.set(undefined);
        this.pdfLoadError.set(false);
    }

    private revokePdfUrl(): void {
        const url = this.pdfUrl();
        if (url && url.startsWith('blob:')) {
            URL.revokeObjectURL(url);
        }
    }

    /**
     * Tracks fullscreen state of the nested PDF viewer to avoid conflicting Escape handling.
     */
    protected onPdfFullscreenChange(isFullscreen: boolean): void {
        this.pdfFullscreenState.set(isFullscreen);
    }

    private synchronizeCurrentState(): void {
        const activeSlideNumber = this.getActiveVideoSlideNumber();
        if (activeSlideNumber !== undefined) {
            this.onVideoSlideNumberChange(activeSlideNumber);
            return;
        }

        const currentPdfPage = this.pdfViewer()?.getCurrentPage();
        if (currentPdfPage !== undefined) {
            this.onPdfCurrentPageChange(currentPdfPage);
        }
    }

    private seekVideoToDisplayedPageNumber(displayedPageNumber: number): void {
        const timestamp = this.synchronizationState().displayedPageNumberToVideoTimestamp.get(displayedPageNumber);
        if (timestamp === undefined) {
            return;
        }

        const shouldResumePlayback = this.isVideoCurrentlyPlaying();

        // Both players synchronously re-emit the active slide from inside seekTo. Guard the whole
        // call so that synchronous echo is suppressed in onVideoSlideNumberChange and cannot bounce
        // the PDF back. The flag is only ever set for the duration of this synchronous call.
        this.isApplyingVideoSeek = true;
        try {
            this.activePlayer()?.seekTo(timestamp, shouldResumePlayback);
        } finally {
            this.isApplyingVideoSeek = false;
        }
    }

    /**
     * Whichever video player is rendered — the template shows exactly one of them, and both expose the same seeking
     * and position API. Everything that drives the video goes through here rather than asking the two in turn, so
     * a rendered player is never silently passed over because it answered "no" rather than "I am not here".
     *
     * Deliberately a method and not a computed: it reads the two viewChild signals on every call, which keeps it
     * tracked by whichever effect asks — the pending-point-out effect has to re-run once a player appears.
     */
    private activePlayer(): VideoPlayerComponent | YouTubePlayerComponent | undefined {
        return this.videoPlayer() ?? this.youtubePlayer();
    }

    private isVideoCurrentlyPlaying(): boolean {
        return this.activePlayer()?.isPlaying() ?? false;
    }

    private getActiveVideoSlideNumber(): number | undefined {
        return this.activePlayer()?.getCurrentSlideNumber();
    }

    private clearSynchronizationTargets(): void {
        this.pendingPdfTargetPage = undefined;
        this.isApplyingVideoSeek = false;
    }

    private computeSynchronizationState(): {
        available: boolean;
        displayedPageNumberToPdfPage: Map<number, number>;
        pdfPageToDisplayedPageNumber: Map<number, number>;
        displayedPageNumberToVideoTimestamp: Map<number, number>;
    } {
        const displayedPageNumbers = this.lectureUnit().attachment?.displayPageNumbers ?? [];
        const transcriptSegments = this.transcriptSegments();

        const displayedPageNumberToPdfPage = new Map<number, number>();
        const pdfPageToDisplayedPageNumber = new Map<number, number>();
        const displayedPageNumberToVideoTimestamp = new Map<number, number>();

        if (!this.hasPdf() || !this.hasTranscript() || !this.hasSyncCapableVideo() || displayedPageNumbers.length === 0) {
            return { available: false, displayedPageNumberToPdfPage, pdfPageToDisplayedPageNumber, displayedPageNumberToVideoTimestamp };
        }

        // displayPageNumbers is indexed in PDF page order: index 0 = PDF page 1, index 1 = PDF page 2, ...
        for (const [pdfIndex, displayedPageNumber] of displayedPageNumbers.entries()) {
            // A page with no detected display number (sentinel -1) has no sync partner. It still
            // occupies a PDF page, so the index keeps counting; we just skip the mapping.
            if (displayedPageNumber === UNDETECTED_DISPLAY_PAGE_NUMBER) {
                continue;
            }
            const pdfPage = pdfIndex + 1;
            // A display page number may appear on several PDF pages; keep the first occurrence as the sync target.
            if (!displayedPageNumberToPdfPage.has(displayedPageNumber)) {
                displayedPageNumberToPdfPage.set(displayedPageNumber, pdfPage);
            }
            pdfPageToDisplayedPageNumber.set(pdfPage, displayedPageNumber);
        }

        // Map each displayed page that exists in the PDF to the first transcript timestamp that mentions it.
        for (const segment of transcriptSegments) {
            const slideNumber = segment.slideNumber;
            if (slideNumber !== undefined && displayedPageNumberToPdfPage.has(slideNumber) && !displayedPageNumberToVideoTimestamp.has(slideNumber)) {
                displayedPageNumberToVideoTimestamp.set(slideNumber, segment.startTime);
            }
        }

        // Synchronization needs at least one page that exists in both the PDF and the video transcript.
        return {
            available: displayedPageNumberToVideoTimestamp.size > 0,
            displayedPageNumberToPdfPage,
            pdfPageToDisplayedPageNumber,
            displayedPageNumberToVideoTimestamp,
        };
    }

    /**
     * Returns the name of the attachment file (including its file extension)
     */
    getFileName(): string {
        if (this.lectureUnit().attachment?.link) {
            const link = this.lectureUnit().attachment!.link!;
            const filename = link.substring(link.lastIndexOf('/') + 1);
            return this.fileService.replaceAttachmentPrefixAndUnderscores(filename);
        }
        return '';
    }

    private completeSlideDownload(): void {
        const unit = this.lectureUnit();
        if (this.history() || this.youtubeVideoId()) {
            return;
        }
        if (!this.hasRenderableVideo() || this.playback()?.entry(unit.id)) {
            this.onCompletion.emit({ lectureUnit: unit, completed: true });
        } else if (unit.lecture?.id) {
            // A collapsed card may have no history yet. Only the server knows which TUM.Live hosts this installation supports.
            this.playbackApi
                .getLecturePlayback(unit.lecture.id)
                .pipe(takeUntilDestroyed(this.destroyRef))
                .subscribe({
                    next: ({ units }) => {
                        if (units.some((row) => row.unitId === unit.id && !row.mediaRevision)) {
                            this.onCompletion.emit({ lectureUnit: unit, completed: true });
                        }
                    },
                    error: () => {
                        /* Keep explicit completion available if the recording cannot be identified. */
                    },
                });
        }
    }

    /** Downloads student version if available, otherwise instructor version. */
    handleDownload() {
        this.scienceService.logEvent(ScienceEventType.LectureOpenUnit, this.lectureUnit().id);

        const link = this.getAttachmentLink();
        const attachment = this.lectureUnit().attachment;

        if (link && attachment) {
            if (attachment.studentVersion) {
                // The endpoint supplies the attachment's display name through Content-Disposition. Keep the unique student-version path as the browser cache key.
                this.fileService.downloadFile(link);
            } else {
                this.fileService.downloadFileByAttachmentName(link, attachment.name!, attachment.version);
            }
            this.completeSlideDownload();
        }
    }

    private getAttachmentLink(): string | undefined {
        const attachment = this.lectureUnit().attachment;
        if (!attachment) {
            return undefined;
        }
        const link = attachment.studentVersion ?? (attachment.link ? this.fileService.createStudentLink(attachment.link) : undefined);
        return link ? addPublicFilePrefix(link) : undefined;
    }

    private getVersionedAttachmentLink(): string | undefined {
        const link = this.getAttachmentLink();
        const attachment = this.lectureUnit().attachment;
        return link && attachment ? this.fileService.addAttachmentVersionToUrl(link, attachment.version) : undefined;
    }

    handleOriginalVersion() {
        this.scienceService.logEvent(ScienceEventType.LectureOpenUnit, this.lectureUnit().id);

        const link = addPublicFilePrefix(this.lectureUnit().attachment!.link);

        if (link) {
            this.fileService.downloadFileByAttachmentName(link, this.lectureUnit().attachment!.name!, this.lectureUnit().attachment!.version);
            this.completeSlideDownload();
        }
    }

    onPlayerFailed(): void {
        this.playerFailed.set(true);
    }

    hasAttachment(): boolean {
        return !!this.lectureUnit().attachment;
    }

    hasVideo(): boolean {
        return !!this.lectureUnit().videoSource;
    }

    /**
     * Returns the matching icon for the file extension of the attachment
     */
    getAttachmentIcon(): IconDefinition {
        if (this.hasVideo()) {
            return faFileVideo;
        }

        if (this.lectureUnit().attachment?.link) {
            const fileExtension = this.lectureUnit().attachment?.link?.split('.').pop()!.toLocaleLowerCase();
            switch (fileExtension) {
                case 'png':
                case 'jpg':
                case 'jpeg':
                case 'gif':
                case 'svg':
                    return faFileImage;
                case 'pdf':
                    return faFilePdf;
                case 'zip':
                case 'tar':
                    return faFileArchive;
                case 'txt':
                case 'rtf':
                case 'md':
                    return faFileLines;
                case 'htm':
                case 'html':
                case 'json':
                    return faFileCode;
                case 'doc':
                case 'docx':
                case 'pages':
                case 'pages-tef':
                case 'odt':
                    return faFileWord;
                case 'csv':
                    return faFileCsv;
                case 'xls':
                case 'xlsx':
                case 'numbers':
                case 'ods':
                    return faFileExcel;
                case 'ppt':
                case 'pptx':
                case 'key':
                case 'odp':
                    return faFilePowerpoint;
                case 'odg':
                case 'odc':
                case 'odi':
                case 'odf':
                    return faFilePen;
                default:
                    return faFile;
            }
        }
        return faFile;
    }
}
