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

const KEY_PREFIX = 'artemisApp.aiExperienceInfo.';

/** The translation key `name` of this page. */
const key = (name: string): string => `${KEY_PREFIX}${name}`;

/**
 * The items `<name>N` for each given N, each with the lead-in `<name>NTitle` when `titled` is set. The translations number their points
 * (`cloudBenefit1`, `cloudBenefit1Title`, `cloudBenefit2`, ...), and a number may be missing, so the numbers are listed.
 */
const numberedItems = (name: string, numbers: readonly number[], titled = true): InfoItem[] =>
    numbers.map((n) => (titled ? { titleKey: key(`${name}${n}Title`), textKey: key(`${name}${n}`) } : { textKey: key(`${name}${n}`) }));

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
            headingKey: key('cloudHeader'),
            paragraphs: [
                { headingKey: key('whatIsIt'), textKey: key('cloudWhatIsIt') },
                { headingKey: key('howDoesItWork'), textKey: key('cloudHowDoesItWork') },
            ],
            lists: [
                { headingKey: key('whatDataProcessed'), tone: 'neutral', items: numberedItems('cloudData', [1, 2, 3], false) },
                { headingKey: key('whatDataNotProcessed'), tone: 'positive', items: numberedItems('cloudDataNot', [1, 2, 3], false) },
                { headingKey: key('benefits'), tone: 'positive', items: numberedItems('cloudBenefit', [1, 2, 3, 4]) },
                { headingKey: key('privacySecurity'), tone: 'positive', items: numberedItems('cloudSecurity', [1, 3, 4, 5]) },
            ],
        },
        {
            id: 'local',
            headingKey: key('localHeader'),
            paragraphs: [
                { headingKey: key('whatIsIt'), textKey: key('localWhatIsIt') },
                { headingKey: key('howDoesItWork'), textKey: key('localHowDoesItWork') },
                { headingKey: key('whatDataProcessed'), textKey: key('localDataProcessed') },
            ],
            lists: [
                { headingKey: key('benefits'), tone: 'positive', items: numberedItems('localBenefit', [1, 2, 3, 4]) },
                { headingKey: key('limitations'), tone: 'caution', items: numberedItems('localLimit', [1, 2, 3]) },
            ],
        },
        {
            id: 'none',
            headingKey: key('noAiHeader'),
            paragraphs: [{ headingKey: key('whatIsIt'), textKey: key('noAiWhatIsIt') }],
            lists: [
                { headingKey: key('whatStillWorks'), tone: 'positive', items: numberedItems('noAiWorks', [1, 2, 3, 4, 5, 6], false) },
                { headingKey: key('whatDoesntWork'), tone: 'negative', items: numberedItems('noAiDoesnt', [1, 2, 3]) },
                { headingKey: key('whenToChoose'), tone: 'neutral', items: numberedItems('noAiWhen', [1, 2, 3, 4], false) },
            ],
        },
        {
            id: 'change',
            headingKey: key('changingChoice'),
            paragraphs: [{ textKey: key('changingChoiceText') }],
            lists: [],
        },
        {
            id: 'storage',
            headingKey: key('dataStorage'),
            paragraphs: [{ textKey: key('dataStorageIntro') }],
            lists: [
                {
                    tone: 'neutral',
                    items: [
                        { titleKey: key('cloudAiLabel'), textKey: key('cloudAiStorage') },
                        { titleKey: key('localAiLabel'), textKey: key('localAiStorage') },
                        { titleKey: key('noAiLabel'), textKey: key('noAiStorage') },
                    ],
                },
            ],
        },
    ];
}
