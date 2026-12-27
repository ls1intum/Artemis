import { Service, inject } from '@angular/core';
import type { TextAssessmentRouteData } from 'app/text/manage/assess/service/text-submission-assessment-resolve.service';
import { ActivatedRoute } from '@angular/router';
import { TextAssessmentEventApi } from 'app/openapi/api/text-assessment-event-api';
import { TextAssessmentEventType } from 'app/text/shared/entities/text-assesment-event.model';
import { AccountService } from 'app/core/auth/account.service';
import { FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { TextBlockType } from 'app/text/shared/entities/text-block.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Location } from '@angular/common';
import { captureException } from 'app/core/error-reporting/capture-exception';

/**
 * A service used to manage sending text assessment events to the server
 */
@Service()
export class TextAssessmentAnalytics {
    private textAssessmentEventApi = inject(TextAssessmentEventApi);
    private accountService = inject(AccountService);
    private location = inject(Location);
    private profileService = inject(ProfileService);

    private route?: ActivatedRoute;
    public analyticsEnabled = false;

    constructor() {
        // retrieve the analytics enabled status from the profile info and set to current property
        const profileInfo = this.profileService.getProfileInfo();
        this.analyticsEnabled = profileInfo.textAssessmentAnalyticsEnabled || false;
    }

    /** The assessment router resolves the participation again when the same editor opens another submission. */
    setComponentRoute(route: ActivatedRoute) {
        this.route = route;
    }

    /**
     * Checks if artemis analytics is enabled, and then submits the prepared event to the server.
     * @param eventType type of the event to be sent
     * @param feedbackType type of the feedback to be sent. It is undefined by default to support simple events too.
     * @param textBlockType type of the text block to be sent. It is undefined by default to support simple events too.
     */
    sendAssessmentEvent(eventType: TextAssessmentEventType, feedbackType: FeedbackType | undefined = undefined, textBlockType: TextBlockType | undefined = undefined) {
        if (!this.analyticsEnabled || !this.route || this.location.path().includes('example-submission')) {
            return;
        }
        const { data, params } = this.route.snapshot;
        const { participation } = (data['textAssessmentData'] as TextAssessmentRouteData | undefined) ?? {};
        // The /new route has neither id. Use the same submission as the editor.
        const submissionId = participation?.submissions?.last()?.id;
        const userId = this.accountService.userIdentity()?.id;
        if (!participation?.id || !submissionId || !userId) {
            return;
        }
        this.textAssessmentEventApi
            .addAssessmentEvent({
                userId,
                courseId: Number(params['courseId']),
                textExerciseId: Number(params['exerciseId']),
                participationId: participation.id,
                submissionId,
                eventType,
                feedbackType,
                segmentType: textBlockType,
            })
            .subscribe({
                error: (e) => captureException('Error sending statistics: ' + e.message),
            });
    }
}
