import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { BuildPhasesEditorComponent } from 'app/programming/manage/build-plan-editor/build-phases-editor/build-phases-editor.component';
import { BuildContainer, showsContainerSettings } from 'app/programming/shared/entities/build-plan-phases.model';

/** Read-only view of the containers of a build plan on the exercise details page; BuildContainerEditorComponent edits them. */
@Component({
    selector: 'jhi-build-containers-details',
    templateUrl: './build-containers-details.component.html',
    imports: [TranslateDirective, ArtemisTranslatePipe, BuildPhasesEditorComponent, TumAetUiTagComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BuildContainersDetailsComponent {
    readonly containers = input.required<BuildContainer[]>();
    readonly isExamMode = input(false);
    /** the image of the exercise's language default, which a container without an image of its own is built with */
    readonly defaultDockerImage = input<string | undefined>();

    /** Only variable names belong on the details page. Their values may be credentials. */
    protected readonly cards = computed(() => {
        const containers = this.containers();
        return containers.map((container) => {
            const { name, dockerImage, timeoutSeconds, repositories, phases, dockerFlags } = container;
            return {
                name,
                dockerImage,
                timeoutSeconds,
                repositories,
                phases,
                showsSettings: showsContainerSettings(container, containers.length),
                dockerFlags: dockerFlags && {
                    network: dockerFlags.network,
                    cpuCount: dockerFlags.cpuCount,
                    memory: dockerFlags.memory,
                    memorySwap: dockerFlags.memorySwap,
                    envVarNames: Object.keys(dockerFlags.env ?? {}).join(', '),
                },
            };
        });
    });
}
