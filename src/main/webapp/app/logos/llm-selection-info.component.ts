import { ChangeDetectionStrategy, Component } from '@angular/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

/** How a list reads at a glance: the icon in front of each item. */
type InfoTone = 'positive' | 'negative' | 'caution' | 'neutral';

interface InfoItem {
    /** An optional bold lead-in in front of the text. */
    readonly titleKey?: string;
    readonly textKey: string;
}

interface InfoList {
    readonly headingKey?: string;
    readonly tone: InfoTone;
    readonly items: readonly InfoItem[];
}

interface InfoParagraph {
    readonly headingKey?: string;
    readonly textKey: string;
}

interface InfoSection {
    readonly id: string;
    readonly headingKey: string;
    readonly paragraphs: readonly InfoParagraph[];
    readonly lists: readonly InfoList[];
}

/**
 * Explains the three AI options (cloud, local, none) to a student. The content is data so that every option is laid out the same way:
 * a short introduction, then one panel per topic with an icon that shows whether the point is a benefit, a limit or neutral information.
 */
@Component({
    selector: 'jhi-llm-selection-info',
    templateUrl: './llm-selection-info.component.html',
    imports: [TranslateDirective],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmSelectionInfoComponent {
    protected readonly sections: readonly InfoSection[] = [
        {
            id: 'cloud',
            headingKey: 'artemisApp.aiExperienceInfo.cloudHeader',
            paragraphs: [
                { headingKey: 'artemisApp.aiExperienceInfo.whatIsIt', textKey: 'artemisApp.aiExperienceInfo.cloudWhatIsIt' },
                { headingKey: 'artemisApp.aiExperienceInfo.howDoesItWork', textKey: 'artemisApp.aiExperienceInfo.cloudHowDoesItWork' },
            ],
            lists: [
                {
                    headingKey: 'artemisApp.aiExperienceInfo.whatDataProcessed',
                    tone: 'neutral',
                    items: [
                        { textKey: 'artemisApp.aiExperienceInfo.cloudData1' },
                        { textKey: 'artemisApp.aiExperienceInfo.cloudData2' },
                        { textKey: 'artemisApp.aiExperienceInfo.cloudData3' },
                    ],
                },
                {
                    headingKey: 'artemisApp.aiExperienceInfo.whatDataNotProcessed',
                    tone: 'positive',
                    items: [
                        { textKey: 'artemisApp.aiExperienceInfo.cloudDataNot1' },
                        { textKey: 'artemisApp.aiExperienceInfo.cloudDataNot2' },
                        { textKey: 'artemisApp.aiExperienceInfo.cloudDataNot3' },
                    ],
                },
                {
                    headingKey: 'artemisApp.aiExperienceInfo.benefits',
                    tone: 'positive',
                    items: [
                        { titleKey: 'artemisApp.aiExperienceInfo.cloudBenefit1Title', textKey: 'artemisApp.aiExperienceInfo.cloudBenefit1' },
                        { titleKey: 'artemisApp.aiExperienceInfo.cloudBenefit2Title', textKey: 'artemisApp.aiExperienceInfo.cloudBenefit2' },
                        { titleKey: 'artemisApp.aiExperienceInfo.cloudBenefit3Title', textKey: 'artemisApp.aiExperienceInfo.cloudBenefit3' },
                        { titleKey: 'artemisApp.aiExperienceInfo.cloudBenefit4Title', textKey: 'artemisApp.aiExperienceInfo.cloudBenefit4' },
                    ],
                },
                {
                    headingKey: 'artemisApp.aiExperienceInfo.privacySecurity',
                    tone: 'positive',
                    items: [
                        { titleKey: 'artemisApp.aiExperienceInfo.cloudSecurity1Title', textKey: 'artemisApp.aiExperienceInfo.cloudSecurity1' },
                        { titleKey: 'artemisApp.aiExperienceInfo.cloudSecurity3Title', textKey: 'artemisApp.aiExperienceInfo.cloudSecurity3' },
                        { titleKey: 'artemisApp.aiExperienceInfo.cloudSecurity4Title', textKey: 'artemisApp.aiExperienceInfo.cloudSecurity4' },
                        { titleKey: 'artemisApp.aiExperienceInfo.cloudSecurity5Title', textKey: 'artemisApp.aiExperienceInfo.cloudSecurity5' },
                    ],
                },
            ],
        },
        {
            id: 'local',
            headingKey: 'artemisApp.aiExperienceInfo.localHeader',
            paragraphs: [
                { headingKey: 'artemisApp.aiExperienceInfo.whatIsIt', textKey: 'artemisApp.aiExperienceInfo.localWhatIsIt' },
                { headingKey: 'artemisApp.aiExperienceInfo.howDoesItWork', textKey: 'artemisApp.aiExperienceInfo.localHowDoesItWork' },
                { headingKey: 'artemisApp.aiExperienceInfo.whatDataProcessed', textKey: 'artemisApp.aiExperienceInfo.localDataProcessed' },
            ],
            lists: [
                {
                    headingKey: 'artemisApp.aiExperienceInfo.benefits',
                    tone: 'positive',
                    items: [
                        { titleKey: 'artemisApp.aiExperienceInfo.localBenefit1Title', textKey: 'artemisApp.aiExperienceInfo.localBenefit1' },
                        { titleKey: 'artemisApp.aiExperienceInfo.localBenefit2Title', textKey: 'artemisApp.aiExperienceInfo.localBenefit2' },
                        { titleKey: 'artemisApp.aiExperienceInfo.localBenefit3Title', textKey: 'artemisApp.aiExperienceInfo.localBenefit3' },
                        { titleKey: 'artemisApp.aiExperienceInfo.localBenefit4Title', textKey: 'artemisApp.aiExperienceInfo.localBenefit4' },
                    ],
                },
                {
                    headingKey: 'artemisApp.aiExperienceInfo.limitations',
                    tone: 'caution',
                    items: [
                        { titleKey: 'artemisApp.aiExperienceInfo.localLimit1Title', textKey: 'artemisApp.aiExperienceInfo.localLimit1' },
                        { titleKey: 'artemisApp.aiExperienceInfo.localLimit2Title', textKey: 'artemisApp.aiExperienceInfo.localLimit2' },
                        { titleKey: 'artemisApp.aiExperienceInfo.localLimit3Title', textKey: 'artemisApp.aiExperienceInfo.localLimit3' },
                    ],
                },
            ],
        },
        {
            id: 'none',
            headingKey: 'artemisApp.aiExperienceInfo.noAiHeader',
            paragraphs: [{ headingKey: 'artemisApp.aiExperienceInfo.whatIsIt', textKey: 'artemisApp.aiExperienceInfo.noAiWhatIsIt' }],
            lists: [
                {
                    headingKey: 'artemisApp.aiExperienceInfo.whatStillWorks',
                    tone: 'positive',
                    items: [
                        { textKey: 'artemisApp.aiExperienceInfo.noAiWorks1' },
                        { textKey: 'artemisApp.aiExperienceInfo.noAiWorks2' },
                        { textKey: 'artemisApp.aiExperienceInfo.noAiWorks3' },
                        { textKey: 'artemisApp.aiExperienceInfo.noAiWorks4' },
                        { textKey: 'artemisApp.aiExperienceInfo.noAiWorks5' },
                        { textKey: 'artemisApp.aiExperienceInfo.noAiWorks6' },
                    ],
                },
                {
                    headingKey: 'artemisApp.aiExperienceInfo.whatDoesntWork',
                    tone: 'negative',
                    items: [
                        { titleKey: 'artemisApp.aiExperienceInfo.noAiDoesnt1Title', textKey: 'artemisApp.aiExperienceInfo.noAiDoesnt1' },
                        { titleKey: 'artemisApp.aiExperienceInfo.noAiDoesnt2Title', textKey: 'artemisApp.aiExperienceInfo.noAiDoesnt2' },
                        { titleKey: 'artemisApp.aiExperienceInfo.noAiDoesnt3Title', textKey: 'artemisApp.aiExperienceInfo.noAiDoesnt3' },
                    ],
                },
                {
                    headingKey: 'artemisApp.aiExperienceInfo.whenToChoose',
                    tone: 'neutral',
                    items: [
                        { textKey: 'artemisApp.aiExperienceInfo.noAiWhen1' },
                        { textKey: 'artemisApp.aiExperienceInfo.noAiWhen2' },
                        { textKey: 'artemisApp.aiExperienceInfo.noAiWhen3' },
                        { textKey: 'artemisApp.aiExperienceInfo.noAiWhen4' },
                    ],
                },
            ],
        },
        {
            id: 'change',
            headingKey: 'artemisApp.aiExperienceInfo.changingChoice',
            paragraphs: [{ textKey: 'artemisApp.aiExperienceInfo.changingChoiceText' }],
            lists: [],
        },
        {
            id: 'storage',
            headingKey: 'artemisApp.aiExperienceInfo.dataStorage',
            paragraphs: [{ textKey: 'artemisApp.aiExperienceInfo.dataStorageIntro' }],
            lists: [
                {
                    tone: 'neutral',
                    items: [
                        { titleKey: 'artemisApp.aiExperienceInfo.cloudAiLabel', textKey: 'artemisApp.aiExperienceInfo.cloudAiStorage' },
                        { titleKey: 'artemisApp.aiExperienceInfo.localAiLabel', textKey: 'artemisApp.aiExperienceInfo.localAiStorage' },
                        { titleKey: 'artemisApp.aiExperienceInfo.noAiLabel', textKey: 'artemisApp.aiExperienceInfo.noAiStorage' },
                    ],
                },
            ],
        },
    ];
}
