import { ChangeDetectionStrategy, Component, OnInit, WritableSignal, computed, inject, signal } from '@angular/core';
import { finalize, firstValueFrom } from 'rxjs';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { IdeSettingsService } from 'app/account/user/settings/exercises/ide-preferences/ide-settings.service';
import { Ide } from 'app/account/user/settings/exercises/ide-preferences/ide.model';

@Component({
    selector: 'jhi-ide-preferences',
    templateUrl: './ide-settings.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        TranslateDirective,
        FaIconComponent,
        FormsModule,
        TumAetUiButtonDirective,
        TumAetUiMessageComponent,
        TumAetUiSelectComponent,
        TumAetUiTableDirective,
        ArtemisTranslatePipe,
    ],
})
export class IdeSettingsComponent implements OnInit {
    private ideSettingsService = inject(IdeSettingsService);

    protected readonly ProgrammingLanguage = ProgrammingLanguage;
    protected readonly faSpinner = faSpinner;
    protected readonly faPlus = faPlus;
    protected readonly faCheck = faCheck;
    protected readonly faCircleInfo = faCircleInfo;
    // Hides the IDE button rows until the predefined IDEs and the saved preferences have loaded, so the
    // selection is not first rendered on the VS Code default and then jumped to the actually saved IDE.
    readonly isLoading = signal<boolean>(true);
    readonly PREDEFINED_IDE = signal<Ide[]>([{ name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' }]);
    readonly defaultIdeOptions = computed(() => this.computeDefaultIdeOptions());

    programmingLanguageToIde: WritableSignal<Map<ProgrammingLanguage, Ide>> = signal(new Map([[ProgrammingLanguage.EMPTY, this.PREDEFINED_IDE()[0]]]));

    readonly assignedProgrammingLanguages = signal<ProgrammingLanguage[]>([]);
    // languages that have no IDE assigned yet
    readonly remainingProgrammingLanguages = signal<ProgrammingLanguage[]>(Object.values(ProgrammingLanguage).filter((x) => x !== ProgrammingLanguage.EMPTY));
    readonly editingLanguage = signal<ProgrammingLanguage | undefined>(undefined);
    readonly isCreating = signal(false);
    readonly draftLanguage = signal<ProgrammingLanguage | undefined>(undefined);
    readonly draftIdeDeepLink = signal<string | undefined>(undefined);
    readonly draftSavePending = signal(false);
    readonly showJetBrainsHelp = computed(() => this.computeShowJetBrainsHelp());
    readonly tableRows = computed(() => this.computeTableRows());

    ngOnInit() {
        void this.initializeIdeSettingsComponent();
    }

    private computeDefaultIdeOptions(): Ide[] {
        const order = ['VS Code', 'Cursor', 'XCode', 'IntelliJ', 'PyCharm', 'CLion'];
        return [...this.PREDEFINED_IDE()].sort((first, second) => order.indexOf(first.name) - order.indexOf(second.name));
    }

    private computeShowJetBrainsHelp(): boolean {
        const hasSavedJetBrainsIde = Array.from(this.programmingLanguageToIde().values()).some((ide) => ide.deepLink.startsWith('jetbrains://'));
        const isEditing = this.isCreating() || this.editingLanguage() !== undefined;
        return hasSavedJetBrainsIde || (isEditing && (this.draftIdeDeepLink()?.startsWith('jetbrains://') ?? false));
    }

    private computeTableRows(): ProgrammingLanguage[] {
        return this.remainingProgrammingLanguages().length ? [...this.assignedProgrammingLanguages(), ProgrammingLanguage.EMPTY] : this.assignedProgrammingLanguages();
    }

    private async initializeIdeSettingsComponent(): Promise<void> {
        try {
            // Load the predefined IDEs and the saved preferences together and only then render, so the
            // selection is shown correctly from the start instead of flashing on the VS Code default.
            const [predefinedIdes, programmingLanguageToIdeMap] = await Promise.all([
                firstValueFrom(this.ideSettingsService.loadPredefinedIdes()),
                this.ideSettingsService.loadIdePreferences(true),
            ]);

            this.PREDEFINED_IDE.set(predefinedIdes);

            if (!programmingLanguageToIdeMap.has(ProgrammingLanguage.EMPTY)) {
                programmingLanguageToIdeMap.set(ProgrammingLanguage.EMPTY, predefinedIdes[0]);
            }

            this.programmingLanguageToIde.set(programmingLanguageToIdeMap);

            // initialize assigned programming languages
            const assignedProgrammingLanguages: ProgrammingLanguage[] = Array.from(programmingLanguageToIdeMap.keys()).filter(
                (x: ProgrammingLanguage) => x !== ProgrammingLanguage.EMPTY,
            );
            this.assignedProgrammingLanguages.set(assignedProgrammingLanguages);

            // initialize remaining programming languages
            this.remainingProgrammingLanguages.set(
                Array.from(Object.values(ProgrammingLanguage).filter((x) => !assignedProgrammingLanguages.includes(x) && x !== ProgrammingLanguage.EMPTY)),
            );
        } finally {
            this.isLoading.set(false);
        }
    }

    changeIde(programmingLanguage: ProgrammingLanguage, ide: Ide) {
        this.ideSettingsService.saveIdePreference(programmingLanguage, ide).subscribe({
            next: (savedIde) => {
                this.programmingLanguageToIde.update((map) => new Map(map.set(programmingLanguage, savedIde)));
            },
            error: () => undefined,
        });
    }

    removeProgrammingLanguage(programmingLanguage: ProgrammingLanguage) {
        this.ideSettingsService.deleteIdePreference(programmingLanguage).subscribe(() => {
            const programmingLanguageToIdeMap: Map<ProgrammingLanguage, Ide> = new Map(this.programmingLanguageToIde());
            programmingLanguageToIdeMap.delete(programmingLanguage);

            this.programmingLanguageToIde.set(programmingLanguageToIdeMap);

            this.remainingProgrammingLanguages.update((languages) => [...languages, programmingLanguage]);
            this.assignedProgrammingLanguages.update((languages) => languages.filter((x) => x !== programmingLanguage));
        });
    }

    startCreating() {
        this.draftLanguage.set(undefined);
        this.draftIdeDeepLink.set(undefined);
        this.isCreating.set(true);
    }

    startEditing(language: ProgrammingLanguage) {
        this.isCreating.set(false);
        this.editingLanguage.set(language);
        this.draftIdeDeepLink.set(this.programmingLanguageToIde().get(language)?.deepLink);
    }

    cancelEditing() {
        this.isCreating.set(false);
        this.editingLanguage.set(undefined);
        this.draftLanguage.set(undefined);
    }

    saveDraft() {
        if (this.draftSavePending()) return;
        const language = this.isCreating() ? this.draftLanguage() : this.editingLanguage();
        const ide = this.PREDEFINED_IDE().find((candidate) => candidate.deepLink === this.draftIdeDeepLink());
        if (!language || !ide) return;
        this.draftSavePending.set(true);
        this.ideSettingsService
            .saveIdePreference(language, ide)
            .pipe(finalize(() => this.draftSavePending.set(false)))
            .subscribe({
                next: (savedIde) => {
                    this.programmingLanguageToIde.update((map) => new Map(map.set(language, savedIde)));
                    if (this.isCreating()) {
                        this.assignedProgrammingLanguages.update((languages) => [...languages, language]);
                        this.remainingProgrammingLanguages.update((languages) => languages.filter((candidate) => candidate !== language));
                    }
                    this.cancelEditing();
                },
                error: () => undefined,
            });
    }
}
