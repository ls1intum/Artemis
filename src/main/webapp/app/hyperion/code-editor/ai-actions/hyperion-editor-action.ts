/** Transient navigation info. Reloads and shared URLs must never start an AI operation. */
export class HyperionEditorAction {
    constructor(
        readonly exerciseId: number,
        readonly action: 'adapt' | 'refine' | 'check',
        readonly completedJobId?: string,
    ) {}
}
