import { Component, effect, inject, input, signal, untracked, viewChild } from '@angular/core';
import { RatingApi } from 'app/openapi/api/rating-api';
import { StarRatingComponent } from 'app/assessment/manage/rating/star-rating/star-rating.component';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { AccountService } from 'app/core/auth/account.service';
import { Observable, Subscription } from 'rxjs';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

@Component({
    selector: 'jhi-rating',
    templateUrl: './rating.component.html',
    styleUrls: ['./rating.component.css'],
    imports: [TranslateDirective, StarRatingComponent],
})
export class RatingComponent {
    private ratingApi = inject(RatingApi);
    private accountService = inject(AccountService);

    /** The stored rating of the result: 0 if there is none, undefined as long as it is not known. */
    public readonly rating = signal<number | undefined>(undefined);
    public readonly disableRating = signal(false);
    protected readonly loadingRating = signal(false);
    private previousResultId?: number;
    private ratingRequest?: Subscription;
    private readonly stars = viewChild(StarRatingComponent);

    readonly result = input<Result>();
    participation = input.required<StudentParticipation>();
    readonly isOwnerOfParticipation = input<boolean>();
    readonly starSize = input('18');
    /**
     * `stacked` puts the prompt above the stars, as the exercise result pages show it.
     * `inline` puts the prompt and the stars on one row for hosts with a column
     * to spare (a side panel, an editor's chrome) and wraps when there is not.
     */
    readonly layout = input<'stacked' | 'inline'>('stacked');

    constructor() {
        // Loads the rating on the first binding and again whenever the result changes to a *different* id: the
        // reference alone changes on every refresh, and refetching then would only repeat the request. The reload is
        // untracked so the participation and account reads inside `loadRating` do not become triggers of their own.
        effect(() => {
            const result = this.result();
            untracked(() => {
                if (result?.id !== this.previousResultId) {
                    this.previousResultId = result?.id;
                    this.loadRating();
                }
            });
        });
    }

    /**
     * Loads the stored rating of the current result.
     * @param onLoaded called once the rating is known, not if the request fails
     */
    loadRating(onLoaded?: () => void) {
        // The rating belongs to one result: a response still pending for the previous one must not overwrite the next, whose
        // first click would then update a rating that does not exist instead of creating it.
        this.ratingRequest?.unsubscribe();
        this.rating.set(undefined);
        this.loadingRating.set(false);
        const result = this.result();
        const participation = this.participation();
        if (!result?.id || !participation) {
            return;
        }
        if (!(this.isOwnerOfParticipation() ?? this.accountService.isOwnerOfParticipation(participation))) {
            return;
        }
        this.loadingRating.set(true);
        this.ratingRequest = this.ratingApi.getRatingForResult(result.id).subscribe({
            next: (rating) => {
                this.loadingRating.set(false);
                this.rating.set(rating ?? 0);
                onLoaded?.();
            },
            // The rating stays unknown, so the next click on a star loads it again
            error: () => {
                this.loadingRating.set(false);
                // The stars show a choice as soon as it is clicked, but this one has not been saved
                const stars = this.stars();
                if (stars) {
                    stars.currentRating = 0;
                }
            },
        });
    }

    onRate(event: { oldValue: number; newValue: number }) {
        const result = this.result();
        if (this.disableRating() || this.loadingRating() || !result) {
            return;
        }

        const oldRating = this.rating();
        if (oldRating === undefined) {
            // Only the stored rating tells whether this choice creates a rating or updates one
            this.loadRating(() => this.onRate(event));
            return;
        }
        this.rating.set(event.newValue);

        this.disableRating.set(true);
        let observable: Observable<number>;
        if (oldRating) {
            observable = this.ratingApi.updateRatingForResult(result.id!, event.newValue);
        } else {
            observable = this.ratingApi.createRatingForResult(result.id!, event.newValue);
        }

        observable
            .subscribe({
                next: (rating) => {
                    if (this.result()?.id === result.id) {
                        this.rating.set(rating);
                    }
                },
                error: () => {
                    // The next click must create or update the rating according to what the server actually saved.
                    if (this.result()?.id === result.id) {
                        this.loadRating();
                    }
                },
            })
            .add(() => this.disableRating.set(false));
    }
}
