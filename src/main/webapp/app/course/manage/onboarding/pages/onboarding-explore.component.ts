import { Component, inject, input } from '@angular/core';
import { Course } from 'app/course/shared/entities/course.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { faArrowRight } from '@fortawesome/free-solid-svg-icons/faArrowRight';
import { faBullseye } from '@fortawesome/free-solid-svg-icons/faBullseye';
import { faChalkboardTeacher } from '@fortawesome/free-solid-svg-icons/faChalkboardTeacher';
import { faCode } from '@fortawesome/free-solid-svg-icons/faCode';
import { faFileAlt } from '@fortawesome/free-solid-svg-icons/faFileAlt';
import { faQuestion } from '@fortawesome/free-solid-svg-icons/faQuestion';
import { faRocket } from '@fortawesome/free-solid-svg-icons/faRocket';
import { faUsers } from '@fortawesome/free-solid-svg-icons/faUsers';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_ATLAS, MODULE_FEATURE_EXAM, MODULE_FEATURE_LECTURE, MODULE_FEATURE_TUTORIALGROUP, ModuleFeature } from 'app/app.constants';

interface ExploreArea {
    name: string;
    path: string;
    icon: IconDefinition;
    feature?: ModuleFeature;
}

@Component({
    selector: 'jhi-onboarding-explore',
    templateUrl: './onboarding-explore.component.html',
    styleUrls: ['./onboarding-pages.css'],
    styles: [
        `
            :host {
                display: block;
            }

            .explore-grid {
                display: grid;
                grid-template-columns: repeat(3, 1fr);
                gap: 1.25rem;
                max-width: 920px;
                margin: 0 auto;
            }

            .explore-card {
                border: 1px solid var(--border-color);
                border-radius: 0.25rem;
                text-align: center;
                padding: 1.75rem 1.25rem;
                transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
                position: relative;
                overflow: hidden;
                display: flex;
                flex-direction: column;
                align-items: center;
                text-decoration: none;
                color: inherit;
                cursor: pointer;
                background: var(--raised-bg);
            }

            .explore-card::before {
                content: '';
                position: absolute;
                top: 0;
                left: 0;
                right: 0;
                height: 3px;
                background: var(--card-accent, var(--primary));
                opacity: 0;
                transition: opacity 0.25s ease;
            }

            .explore-card:hover {
                text-decoration: none !important;
                box-shadow: 0 2px 8px color-mix(in srgb, var(--shadow-color) 8%, transparent);
                transform: translateY(-1px);
                border-color: transparent;
            }

            .explore-card:hover::before {
                opacity: 1;
            }

            .explore-card h5 {
                margin-bottom: 0.5rem;
                font-weight: 600;
            }

            .explore-card p {
                color: var(--text-body-secondary);
                font-size: var(--text-sm);
                margin-bottom: 1rem;
                line-height: 1.45;
                flex: 1;
            }

            .explore-card--exercises {
                --card-accent: var(--category-indigo);
            }

            .explore-card--lectures {
                --card-accent: var(--category-sky);
            }

            .explore-card--tutorialGroups {
                --card-accent: var(--category-violet);
            }

            .explore-card--exams {
                --card-accent: var(--category-amber);
            }

            .explore-card--competencies {
                --card-accent: var(--category-green);
            }

            .explore-card--faqs {
                --card-accent: var(--category-pink);
            }

            .explore-icon-wrapper {
                width: 56px;
                height: 56px;
                border-radius: 0.25rem;
                display: inline-flex;
                align-items: center;
                justify-content: center;
                margin-bottom: 1rem;
                color: var(--text-on-dark);
                background: var(--card-accent, var(--primary));
                box-shadow: 0 2px 6px color-mix(in srgb, var(--shadow-color) 10%, transparent);
                /* stylelint-disable-next-line declaration-property-value-allowed-list -- the size of an icon */
                font-size: 1.25rem;
            }

            .explore-link {
                font-weight: 600;
                font-size: var(--text-sm);
                text-decoration: none;
                display: inline-flex;
                align-items: center;
                gap: 0.35rem;
                color: color-mix(in srgb, var(--card-accent, var(--primary)) 60%, var(--body-color));
                transition: gap 0.2s ease;
            }

            .explore-link:hover {
                gap: 0.6rem;
            }

            .explore-grid--compact {
                gap: 8px;
                max-width: none;
            }

            @container form-page (max-width: 56rem) {
                .explore-grid--compact {
                    grid-template-columns: repeat(2, 1fr);
                }
            }

            @container form-page (max-width: 36rem) {
                .explore-grid--compact {
                    grid-template-columns: 1fr;
                }
            }

            .explore-grid--compact .explore-card {
                display: grid;
                grid-template-columns: auto 1fr;
                align-content: start;
                align-items: start;
                gap: 0 12px;
                padding: 12px;
                text-align: start;
                border-radius: var(--tumaet-ui-radius-md);
            }

            .explore-grid--compact .explore-icon-wrapper {
                grid-row: span 2;
                width: var(--control-height);
                height: var(--control-height);
                margin: 0;
                font-size: var(--text-sm);
                border-radius: var(--tumaet-ui-radius-md);
            }

            .explore-grid--compact .explore-card h5 {
                margin: 0;
                font-size: var(--text-sm);
                font-weight: 700;
                line-height: 1.25rem;
            }

            .explore-grid--compact .explore-card p {
                margin: 0;
                font-size: var(--text-sm);
            }
        `,
    ],
    imports: [TranslateDirective, RouterLink, FaIconComponent],
})
export class OnboardingExploreComponent {
    private readonly profileService = inject(ProfileService);

    readonly course = input.required<Course>();

    /** Whether to show small cards only, for a page that has a heading of its own. */
    readonly compact = input(false);

    private readonly allAreas: ExploreArea[] = [
        { name: 'exercises', path: 'exercises', icon: faCode },
        { name: 'lectures', path: 'lectures', icon: faChalkboardTeacher, feature: MODULE_FEATURE_LECTURE },
        { name: 'tutorialGroups', path: 'tutorial-groups', icon: faUsers, feature: MODULE_FEATURE_TUTORIALGROUP },
        { name: 'exams', path: 'exams', icon: faFileAlt, feature: MODULE_FEATURE_EXAM },
        { name: 'competencies', path: 'competency-management', icon: faBullseye, feature: MODULE_FEATURE_ATLAS },
        { name: 'faqs', path: 'faqs', icon: faQuestion },
    ];
    protected readonly areas = this.allAreas.filter(({ feature }) => !feature || this.profileService.isModuleFeatureActive(feature));

    protected readonly faArrowRight = faArrowRight;
    protected readonly faRocket = faRocket;
}
