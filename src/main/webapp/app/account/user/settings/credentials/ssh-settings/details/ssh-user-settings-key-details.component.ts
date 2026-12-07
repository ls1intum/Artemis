import { Component, OnDestroy, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { DocumentationLinkComponent } from 'app/shared-ui/components/documentation-link/documentation-link.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { Subject, Subscription, concatMap, filter, tap } from 'rxjs';
import { ActivatedRoute, Router } from '@angular/router';
import { faEdit } from '@fortawesome/free-solid-svg-icons/faEdit';
import { faSave } from '@fortawesome/free-solid-svg-icons/faSave';
import { DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiListComponent, TumAetUiListItemDirective } from '@tumaet/ui-angular/list';
import { TumAetUiRadioButtonComponent } from '@tumaet/ui-angular/radio-button';
import { AlertService } from 'app/foundation/service/alert.service';
import { getOS } from 'app/foundation/util/os-detector.util';
import { UserSshPublicKey } from 'app/programming/shared/entities/user-ssh-public-key.model';
import dayjs from 'dayjs/esm';
import { FormsModule } from '@angular/forms';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { SshUserSettingsService } from 'app/account/user/settings/credentials/ssh-settings/ssh-user-settings.service';
import { findSshPublicKeyProblem } from 'app/account/user/settings/credentials/ssh-settings/ssh-public-key.util';

@Component({
    selector: 'jhi-account-information',
    templateUrl: './ssh-user-settings-key-details.component.html',
    styleUrls: ['../../../user-settings.css', '../ssh-user-settings.component.css'],
    imports: [
        TranslateDirective,
        DocumentationLinkComponent,
        FormsModule,
        TumAetUiDatePickerComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        TumAetUiButtonComponent,
        TumAetUiInputDirective,
        TumAetUiListComponent,
        TumAetUiListItemDirective,
        TumAetUiRadioButtonComponent,
    ],
})
export class SshUserSettingsKeyDetailsComponent implements OnInit, OnDestroy {
    private sshUserSettingsService = inject(SshUserSettingsService);
    readonly route = inject(ActivatedRoute);
    readonly router = inject(Router);
    readonly alertService = inject(AlertService);

    readonly documentationType: DocumentationType = 'SshSetup';
    private readonly validationErrorKeys = [
        'invalidKeyFormat',
        'certificateNotAccepted',
        'keyTypeNotAccepted',
        'rsaKeyTooShort',
        'keyTooLong',
        'keyNotAccepted',
        'keyExpiryDateInPast',
        'tooManyKeys',
        'keyLabelTooLong',
    ];

    protected readonly faEdit = faEdit;
    protected readonly faSave = faSave;

    subscription!: Subscription; // assigned in ngOnInit(), before ngOnDestroy() unsubscribes

    // state change variables
    readonly isCreateMode = signal(false); // true when creating new key, false when viewing existing key
    readonly isLoading = signal(true);

    readonly copyInstructions = signal<string>('');
    selectedOption: string = 'doNotUseExpiration';

    // Key details from input fields
    displayedKeyLabel = '';
    readonly displayedSshKey = signal('');
    protected readonly typingKey = signal(false);
    displayedKeyHash = '';
    readonly hasExpired = signal<boolean | undefined>(false);
    readonly displayedExpiryDate = signal<dayjs.Dayjs | undefined>(undefined);
    readonly isExpiryDateValid = signal<boolean>(false);
    /** The picker keeps its last valid date while the typed text is not a date, so the text validity is tracked separately. */
    private readonly expiryTextValid = signal(true);
    /** Days from today that the quick choices above the picker set the expiry to. */
    protected readonly expiryPresetDays = [30, 90, 180];
    /** The first day a key can expire on: a key that expires today would be of no use. */
    protected readonly earliestExpiryDay = computed(() => this.currentDate().add(1, 'day').startOf('day'));
    /** The expiry date is required and must lie in the future; while the text is not a date, the picker explains that itself. */
    protected readonly expiryDateMissingOrInvalid = computed(() => this.expiryTextValid() && !this.isExpiryDateValid());
    /** A valid date that is too early gets its own explanation, where a missing or unreadable one gets the general one. */
    protected readonly expiryDateTooEarly = computed(() => {
        const date = this.displayedExpiryDate();
        return this.expiryTextValid() && !!date?.isValid() && date.isBefore(this.earliestExpiryDay(), 'day');
    });
    /** The quick choice that the current expiry date equals, if any. */
    protected readonly activeExpiryPresetDays = computed(() => {
        const date = this.displayedExpiryDate();
        return date ? this.expiryPresetDays.find((days) => date.isSame(this.currentDate().add(days, 'day'), 'day')) : undefined;
    });
    readonly displayCreationDate = signal<dayjs.Dayjs | undefined>(undefined);
    readonly displayedLastUsedDate = signal<dayjs.Dayjs | undefined>(undefined);
    readonly currentDate = signal<dayjs.Dayjs>(dayjs());
    private readonly expiryPicker = viewChild(TumAetUiDatePickerComponent);

    private dialogErrorSource = new Subject<string>();
    dialogError$ = this.dialogErrorSource.asObservable();

    protected readonly keyProblem = computed(() => findSshPublicKeyProblem(this.displayedSshKey()));
    protected readonly keyHint = computed(() => (this.isCreateMode() && !this.typingKey() ? this.keyProblem() : undefined));

    /** Show feedback immediately after paste or drop, and after leaving the field for keyboard edits. */
    protected onKeyInput(event: Event) {
        this.typingKey.set(
            event instanceof InputEvent && (event.isComposing || event.inputType.startsWith('delete') || (event.inputType === 'insertText' && event.data?.length === 1)),
        );
    }

    ngOnInit() {
        this.setMessageBasedOnOS(getOS());
        this.currentDate.set(dayjs());

        this.subscription = this.route.params
            .pipe(
                filter((params) => {
                    const keyId = Number(params['keyId']);
                    if (keyId) {
                        this.isCreateMode.set(false);
                        return true;
                    } else {
                        this.isLoading.set(false);
                        this.isCreateMode.set(true);
                        return false;
                    }
                }),
                concatMap((params) => {
                    return this.sshUserSettingsService.getSshPublicKey(Number(params['keyId']));
                }),
                tap((publicKey: UserSshPublicKey) => {
                    this.displayedSshKey.set(publicKey.publicKey);
                    this.displayedKeyLabel = publicKey.label;
                    this.displayedKeyHash = publicKey.keyHash;
                    this.displayCreationDate.set(publicKey.creationDate);
                    this.displayedExpiryDate.set(publicKey.expiryDate);
                    this.displayedLastUsedDate.set(publicKey.lastUsedDate);
                    this.hasExpired.set(publicKey.expiryDate && dayjs().isAfter(dayjs(publicKey.expiryDate)));
                    this.isLoading.set(false);
                }),
            )
            .subscribe();
    }

    ngOnDestroy() {
        this.subscription.unsubscribe();
    }

    saveSshKey() {
        const newUserSshKey: Partial<UserSshPublicKey> = {
            label: this.displayedKeyLabel,
            publicKey: this.displayedSshKey().trim(),
            expiryDate: this.displayedExpiryDate(),
        };
        this.sshUserSettingsService.addNewSshPublicKey(newUserSshKey as UserSshPublicKey).subscribe({
            next: () => {
                this.alertService.success('artemisApp.userSettings.sshSettingsPage.saveSuccess');
                this.goBack();
            },
            error: (error) => {
                const errorKey = error.error.errorKey;
                if (this.validationErrorKeys.includes(errorKey)) {
                    this.alertService.error(`artemisApp.userSettings.sshSettingsPage.${errorKey}`);
                } else {
                    this.alertService.error('artemisApp.userSettings.sshSettingsPage.saveFailure');
                }
            },
        });
    }

    goBack() {
        void this.router.navigate(['/user-settings/credentials']);
    }

    /**
     * The key stays valid through the day it expires on, so the date is kept at the end of that day. The picker hands over the start of the day.
     */
    onExpiryDateChange(date: dayjs.Dayjs | undefined) {
        this.displayedExpiryDate.set(date?.endOf('day'));
        this.validateExpiryDate();
    }

    /** Sets the expiry to the end of the day the given number of days from today. */
    selectExpiryPreset(days: number) {
        this.onExpiryDateChange(dayjs().add(days, 'day'));
        // Choosing the preset that is already shown must still replace text typed over it, which the bound value alone would keep.
        this.expiryPicker()?.replaceValue(this.displayedExpiryDate());
    }

    onExpiryTextValidityChange(isValid: boolean) {
        this.expiryTextValid.set(isValid);
        this.validateExpiryDate();
    }

    /**
     * A valid expiry date is a date from tomorrow on. The calendar greys out the days before, but text typed into the field is not limited by it, so
     * an earlier date is rejected here.
     */
    validateExpiryDate() {
        const date = this.displayedExpiryDate();
        this.isExpiryDateValid.set(this.expiryTextValid() && !!date?.isValid() && !date.isBefore(this.earliestExpiryDay(), 'day'));
    }

    private setMessageBasedOnOS(os: string): void {
        switch (os) {
            case 'Windows':
                this.copyInstructions.set('cat ~/.ssh/id_ecdsa_artemis.pub | clip');
                break;
            case 'MacOS':
                this.copyInstructions.set('pbcopy < ~/.ssh/id_ecdsa_artemis.pub');
                break;
            case 'Linux':
                this.copyInstructions.set('xclip -selection clipboard < ~/.ssh/id_ecdsa_artemis.pub');
                break;
            case 'Android':
                this.copyInstructions.set('termux-clipboard-set < ~/.ssh/id_ecdsa_artemis.pub');
                break;
            default:
                this.copyInstructions.set('Ctrl + C');
        }
    }
}
