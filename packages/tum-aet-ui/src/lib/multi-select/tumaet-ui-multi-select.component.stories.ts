import { FormsModule } from '@angular/forms';
import { argsToTemplate, moduleMetadata } from '@storybook/angular-vite';
import type { Meta, StoryObj } from '@storybook/angular-vite';
import { expect, fireEvent, fn, screen, waitFor, waitForElementToBeRemoved } from 'storybook/test';
import { formStoryDecorator } from '../../../.storybook/story-decorators';
import { TumAetUiChipComponent } from '../chip/tumaet-ui-chip.component';
import { TumAetUiMultiSelectComponent } from './tumaet-ui-multi-select.component';

const eventTypes = [
    { code: 'lectures', label: 'Lectures' },
    { code: 'exercises', label: 'Exercises' },
    { code: 'tutorials', label: 'Tutorials' },
    { code: 'exams', label: 'Exams' },
];

const meta = {
    title: 'Forms/Multi Select',
    component: TumAetUiMultiSelectComponent,
    args: {
        ariaLabel: 'Event types',
        selectionChange: fn(),
        optionLabel: 'label',
        optionValue: 'code',
        options: eventTypes,
        placeholder: 'Choose event types',
    },
    argTypes: {
        size: {
            control: 'inline-radio',
            options: [undefined, 'small', 'large'],
        },
        selectionChange: { control: false },
    },
    decorators: [
        formStoryDecorator,
        moduleMetadata({
            imports: [FormsModule],
        }),
    ],
} satisfies Meta<TumAetUiMultiSelectComponent>;

export default meta;

type Story = StoryObj<TumAetUiMultiSelectComponent>;

export const Default: Story = {};

export const ChoosesSeveralOptions: Story = {
    parameters: {
        docs: {
            story: { autoplay: true },
        },
    },
    play: async ({ args, canvas, userEvent }) => {
        const trigger = canvas.getByRole('combobox', { name: 'Event types' });
        await userEvent.click(trigger);
        await userEvent.click(await screen.findByRole('option', { name: 'Lectures' }));
        await userEvent.click(await screen.findByRole('option', { name: 'Exams' }));

        await expect(trigger).toHaveTextContent('Lectures, Exams');
        await expect(args.selectionChange).toHaveBeenLastCalledWith(['lectures', 'exams']);
        await expect(await screen.findByRole('listbox', { name: 'Event types' })).toHaveAttribute('aria-multiselectable', 'true');
    },
};

export const CountsBeyondTheLabelLimit: Story = {
    args: { maxSelectedLabels: 1 },
    play: async ({ canvas, userEvent }) => {
        const trigger = canvas.getByRole('combobox', { name: 'Event types' });
        await userEvent.click(trigger);
        await userEvent.click(await screen.findByRole('option', { name: 'Lectures' }));
        await userEvent.click(await screen.findByRole('option', { name: 'Exercises' }));

        await expect(trigger).toHaveTextContent('2 selected');
    },
};

export const KeyboardInteraction: Story = {
    tags: ['!dev', '!autodocs'],
    play: async ({ args, canvas, userEvent }) => {
        const trigger = canvas.getByRole('combobox', { name: 'Event types' });
        await userEvent.tab();
        await expect(trigger).toHaveFocus();

        // ArrowDown opens the panel on the first option, and focus stays on the trigger while the arrows move through the options.
        await userEvent.keyboard('{ArrowDown}');
        const listbox = await screen.findByRole('listbox', { name: 'Event types' });
        // The list key manager reads keyCode, which the simulated key press leaves unset.
        await fireEvent.keyDown(trigger, { key: 'ArrowDown', keyCode: 40 });
        await userEvent.keyboard(' ');
        await expect(args.selectionChange).toHaveBeenLastCalledWith(['exercises']);
        // The panel stays open for further choices once it has faded in.
        await waitFor(() => expect(listbox).toBeVisible());

        const listboxRemoved = waitForElementToBeRemoved(listbox);
        await userEvent.keyboard('{Escape}');
        await listboxRemoved;
        await expect(trigger).toHaveFocus();
        await expect(trigger).toHaveTextContent('Exercises');
    },
};

/**
 * `outlined` matches the outlined buttons of a toolbar. A `#selectedItems` template replaces the summary in the trigger, here with a
 * chip for each chosen event type.
 */
export const Outlined: Story = {
    args: { variant: 'outlined', size: 'small' },
    decorators: [moduleMetadata({ imports: [TumAetUiChipComponent] })],
    render: (args) => ({
        props: { ...args, selected: ['lectures', 'exams'] },
        template: `
            <tumaet-ui-multi-select ${argsToTemplate(args)} [(ngModel)]="selected">
                <ng-template #selectedItems let-chosen>
                    @for (option of chosen; track option.code) {
                        <tumaet-ui-chip size="small" [label]="option.label" />
                    }
                </ng-template>
            </tumaet-ui-multi-select>
        `,
    }),
};
