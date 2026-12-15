import { ChangeDetectionStrategy, Component, computed, inject, input, linkedSignal } from '@angular/core';
import { TUM_AET_UI_TRANSLATOR } from '../i18n/tumaet-ui-translations';

/**
 * Round portrait of a person that shows their initials when there is no `imageUrl` or the image fails to load. It is an image named
 * after the person; set `decorative` where the name is shown beside it, so a screen reader does not announce the person twice.
 */
@Component({
    selector: 'tumaet-ui-avatar',
    templateUrl: './tumaet-ui-avatar.component.html',
    styleUrl: './tumaet-ui-avatar.component.css',
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: {
        '[attr.role]': 'decorative() ? null : "img"',
        '[attr.aria-label]': 'decorative() ? null : accessibleName()',
        '[attr.aria-hidden]': 'decorative() ? "true" : null',
        '[attr.data-size]': 'size()',
    },
})
export class TumAetUiAvatarComponent {
    private readonly translator = inject(TUM_AET_UI_TRANSLATOR);

    /**
     * Name of the person: the accessible name of the avatar and the source of its initials, the first letters of the first and last
     * word, or the first two letters of a single word. A blank name shows "?" and reads as the translated "Unknown person".
     */
    readonly name = input.required<string>();
    /** Portrait to show. The initials stand in while it is missing or after it fails to load; a new URL is tried again. */
    readonly imageUrl = input<string>();
    readonly size = input<'small' | 'default' | 'large'>('default');
    /** Hides the avatar from assistive technology, for an avatar beside the visible name of the same person. */
    readonly decorative = input(false);
    protected readonly failed = linkedSignal({ source: this.imageUrl, computation: () => false });
    protected readonly accessibleName = computed(() => {
        this.translator.translationChanges?.();
        return this.name().trim() || this.translator.translate('tumAetUi.avatar.unknown');
    });
    protected readonly initials = computed(() => {
        const graphemes = (text: string) => Array.from(new Intl.Segmenter(undefined, { granularity: 'grapheme' }).segment(text), (part) => part.segment);
        const words = this.name()
            .trim()
            .split(/\s+/)
            .map((word) => graphemes(word).filter((part) => /\p{L}/u.test(part)))
            .filter((letters) => letters.length);
        if (!words.length) {
            return '?';
        }
        return (words.length > 1 ? [words[0][0], words[words.length - 1][0]] : words[0].slice(0, 2)).join('').toLocaleUpperCase();
    });
}
