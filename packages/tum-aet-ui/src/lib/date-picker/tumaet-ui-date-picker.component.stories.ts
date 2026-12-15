import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCircleQuestion } from '@fortawesome/free-solid-svg-icons';
import { argsToTemplate, moduleMetadata } from '@storybook/angular-vite';
import type { Meta, StoryObj } from '@storybook/angular-vite';
import dayjs from 'dayjs/esm';
import { expect, screen, waitForElementToBeRemoved, within } from 'storybook/test';
import { formStoryDecorator } from '../../../.storybook/story-decorators';
import { TumAetUiTooltipDirective } from '../tooltip/tumaet-ui-tooltip.directive';
import { TumAetUiDatePickerComponent } from './tumaet-ui-date-picker.component';

const meta = {
    title: 'Forms/Date Picker',
    component: TumAetUiDatePickerComponent,
    args: {
        ariaLabel: 'Deadline',
        labelName: 'Deadline',
        value: dayjs('2026-06-13T08:30:00'),
    },
    argTypes: {
        value: {
            control: false,
        },
        startAt: { control: false },
        min: { control: false },
        max: { control: false },
        valueChange: { control: false },
        inputValidityChange: { control: false },
        touch: { control: false },
    },
    decorators: [formStoryDecorator],
} satisfies Meta<TumAetUiDatePickerComponent>;

export default meta;

type Story = StoryObj<TumAetUiDatePickerComponent>;

export const Default: Story = {};

/** A compact date field for a table toolbar of 40px: the label is hidden, and the field is about 34px high and 10rem wide at least. */
export const SmallDateOnly: Story = {
    args: {
        size: 'small',
        dateOnly: true,
        hideLabelName: true,
        hideValidationMessage: true,
        shouldDisplayTimeZoneWarning: false,
    },
};

export const CalendarInteraction: Story = {
    tags: ['!dev', '!autodocs'],
    play: async ({ canvas, userEvent }) => {
        const trigger = canvas.getByRole('button', { name: 'Open calendar' });
        await userEvent.click(trigger);

        const dialog = await screen.findByRole('dialog', { name: 'Choose date and time' });
        await expect(within(dialog).getByRole('grid')).toBeVisible();
        const selectedDay = within(dialog).getByRole('gridcell', { selected: true }).querySelector('button');
        await expect(selectedDay).toHaveFocus();

        const dialogRemoved = waitForElementToBeRemoved(dialog);
        await userEvent.keyboard('{Escape}');
        await dialogRemoved;
        await expect(trigger).toHaveFocus();

        await userEvent.click(canvas.getByRole('button', { name: 'Clear date' }));
        const input = canvas.getByRole('combobox', { name: 'Deadline' });
        await expect(input).toHaveFocus();
        await expect(getComputedStyle(input).outlineWidth).toBe('2px');
    },
};

/** An element marked `tumAetUiDatePickerLabelAddon`, here a help icon that explains the range, follows the label on its line. */
export const LimitedRange: Story = {
    args: {
        value: dayjs('2026-06-15T08:30:00'),
        min: dayjs('2026-06-10'),
        max: dayjs('2026-06-20'),
    },
    decorators: [moduleMetadata({ imports: [FaIconComponent, TumAetUiTooltipDirective] })],
    render: (args) => ({
        props: { ...args, faCircleQuestion },
        template: `
            <tumaet-ui-date-picker ${argsToTemplate(args)}>
                <fa-icon
                    tumAetUiDatePickerLabelAddon
                    [icon]="faCircleQuestion"
                    tabindex="0"
                    role="img"
                    aria-label="Help"
                    tumAetUiTooltip="Choose a day from 10 to 20 June."
                />
            </tumaet-ui-date-picker>
        `,
    }),
    play: async ({ canvas, userEvent }) => {
        await userEvent.click(canvas.getByRole('button', { name: 'Open calendar' }));

        const dialog = await screen.findByRole('dialog', { name: 'Choose date and time' });
        const before = dialog.querySelector('button[data-date="2026-06-09"]');
        const inside = dialog.querySelector('button[data-date="2026-06-12"]');
        await expect(before).toHaveAttribute('aria-disabled', 'true');
        await expect(inside).not.toHaveAttribute('aria-disabled');
    },
};

export const TimeOnly: Story = {
    args: {
        ariaLabel: 'Session start',
        labelName: 'Session start',
        timeOnly: true,
    },
    play: async ({ canvas, userEvent }) => {
        const field = canvas.getByRole('combobox', { name: 'Session start' });
        await expect(field).toHaveValue('08:30');

        const trigger = canvas.getByRole('button', { name: 'Open clock' });
        await userEvent.click(trigger);

        const dialog = await screen.findByRole('dialog', { name: 'Choose time' });
        await expect(within(dialog).queryByRole('grid')).toBeNull();

        const hour = within(dialog).getByRole('textbox', { name: 'Hour' });
        await userEvent.clear(hour);
        await userEvent.type(hour, '10');
        await userEvent.tab();

        await expect(field).toHaveValue('10:30');
    },
};

export const TimeOnlyInvalid: Story = {
    args: {
        ariaLabel: 'Session start',
        labelName: 'Session start',
        timeOnly: true,
    },
    tags: ['!autodocs'],
    play: async ({ canvas, userEvent }) => {
        const field = canvas.getByRole('combobox', { name: 'Session start' });
        await userEvent.clear(field);
        await userEvent.type(field, '13.06.2026 08:30');

        await expect(canvas.getByRole('alert')).toHaveTextContent('Enter a valid time.');
    },
};

export const InlineTime: Story = {
    args: {
        ariaLabel: 'Session start',
        labelName: 'Session start',
        timeOnly: true,
        inline: true,
    },
    play: async ({ canvas, userEvent }) => {
        // No field to open: the steppers are the control, shown in place.
        await expect(canvas.queryByRole('combobox')).toBeNull();
        const hour = canvas.getByRole('textbox', { name: 'Hour' });
        await expect(hour).toHaveValue('08');

        await userEvent.click(canvas.getByRole('button', { name: 'Increment hour' }));
        await expect(hour).toHaveValue('09');
    },
};

export const Invalid: Story = {
    args: {
        invalid: true,
        value: undefined,
    },
};

export const Disabled: Story = {
    args: {
        disabled: true,
    },
};
