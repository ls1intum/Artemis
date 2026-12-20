import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MessageEditorDom } from './message-editor-dom';

describe('Message editor editing transactions', () => {
    let root: HTMLDivElement;
    let editor: MessageEditorDom;
    const changed = vi.fn();

    function select(node: Node, start: number, end = start) {
        const range = document.createRange();
        range.setStart(node, start);
        range.setEnd(node, end);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
    }

    beforeEach(() => {
        changed.mockClear();
        root = document.createElement('div');
        document.body.append(root);
        editor = new MessageEditorDom(root, changed);
    });
    afterEach(() => root.remove());

    it.each(['ul', 'ol'])('continues a %s list at the caret and exits a new empty item with one undo step each', (list) => {
        const original = list === 'ul' ? '- first' : '1. first';
        editor.load(original);
        select(root.querySelector('li')!.firstChild!, 5);
        expect(editor.insertListItem()).toBe(true);
        expect(root.querySelectorAll(`${list} > li`)).toHaveLength(2);
        const caret = window.getSelection()!.getRangeAt(0);
        expect(root.querySelectorAll('li')[1].contains(caret.startContainer)).toBe(true);
        expect(editor.insertListItem()).toBe(true);
        expect(root.querySelectorAll('li')).toHaveLength(1);
        expect(root.querySelector(':scope > p')).not.toBeNull();
        editor.undo();
        expect(root.querySelectorAll('li')).toHaveLength(2);
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith(original);
        editor.redo();
        editor.insertText('second');
        expect(changed).toHaveBeenLastCalledWith(list === 'ul' ? '- first\n- second' : '1. first\n2. second');
    });

    it('splits a formatted item, preserves reference payloads and carries typing marks to the next item', () => {
        const original = '- **first last** [user]Anna(anna)[/user]';
        editor.load(original);
        select(root.querySelector('strong')!.firstChild!, 6);
        editor.insertListItem();
        expect(Array.from(root.querySelectorAll('li'), (item) => item.textContent)).toEqual(['first ', 'last @Anna']);
        expect(root.querySelectorAll('li')[1].querySelector('[data-message-reference]')?.getAttribute('data-message-reference')).toBe('[user]Anna(anna)[/user]');
        editor.insertText('new ');
        expect(changed).toHaveBeenLastCalledWith('- **first**\n- **new last** [user]Anna(anna)[/user]');
        editor.undo();
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith(original);
    });

    it.each([6, 10])('continues a loose list inside its paragraph when splitting at offset %s', (offset) => {
        editor.load('- first tail\n\n- second');
        const original = root.innerHTML;
        select(root.querySelector('li > p')!.firstChild!, offset);
        editor.insertListItem();
        editor.insertText('new ');
        const next = root.querySelectorAll('li')[1];
        expect(next.childNodes).toHaveLength(1);
        expect(next.querySelector('p')?.textContent).toBe(offset === 6 ? 'new tail' : 'new ');
        editor.undo();
        editor.undo();
        expect(root.innerHTML).toBe(original);
        expect(changed).toHaveBeenLastCalledWith('- first tail\n- second');
    });

    it('replaces a selection across sibling items, preserving both unselected edges and subsequent items', () => {
        editor.load('- Before old\n- old After\n- Keep');
        const items = root.querySelectorAll('li');
        const range = document.createRange();
        range.setStart(items[0].firstChild!, 7);
        range.setEnd(items[1].firstChild!, 3);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        editor.insertListItem();
        expect(changed).toHaveBeenLastCalledWith('- Before\n- After\n- Keep');
        expect(root.querySelectorAll('li')).toHaveLength(3);
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('- Before old\n- old After\n- Keep');
        expect(window.getSelection()!.toString()).toBe('oldold');
    });

    it('keeps a pending upload at its original word after another item is split', () => {
        editor.load('- Before\n- After');
        select(root.querySelectorAll('li')[1].firstChild!, 2);
        const captured = editor.captureEntitySelection()!;
        select(root.querySelector('li')!.firstChild!, 3);
        editor.insertListItem();
        editor.insertMarkdown('![pending.png](/pending.png)', editor.resolveEntitySelection(captured));
        expect(changed).toHaveBeenLastCalledWith('- Bef\n- ore\n- Af![pending.png](/pending.png)ter');
    });

    it('splits a nested item without changing its parent list or unselected sibling', () => {
        editor.load('- parent\n  - child tail\n  - sibling');
        const item = root.querySelector('li li')!;
        select(item.firstChild!, 6);
        editor.insertListItem();
        expect(Array.from(root.querySelectorAll('li > ul > li'), (child) => child.textContent)).toEqual(['child ', 'tail', 'sibling']);
        expect(root.querySelectorAll(':scope > ul > li')).toHaveLength(1);
        editor.undo();
        expect(root.querySelectorAll('li > ul > li')).toHaveLength(2);
    });

    it.each(['plain text', '```\ncode\n```', '- item\n\n  ```\n  code\n  ```'])('keeps non-list or code editing on its existing path: %s', (message) => {
        editor.load(message);
        const text = root.querySelector('code')?.firstChild ?? root.querySelector('p')?.firstChild ?? root.querySelector('li')!.firstChild!;
        select(text!, 0);
        changed.mockClear();
        expect(editor.insertListItem()).toBe(false);
        expect(changed).not.toHaveBeenCalled();
    });

    it('converts a typed list marker on a soft line and keeps undo, redo and following text', () => {
        editor.load('Introduction');
        select(root.querySelector('p')!.firstChild!, 12);
        editor.insertText('\n-');
        expect(editor.convertTypedListMarker(' ')).toBe(true);
        editor.insertText('Item');
        expect(root.querySelector('ul > li')?.textContent).toBe('Item');
        expect(changed).toHaveBeenLastCalledWith('Introduction\n\n- Item');
        editor.undo();
        editor.undo();
        expect(root.querySelector('ul')).toBeNull();
        expect(root.textContent).toBe('Introduction-');
        editor.redo();
        editor.redo();
        expect(root.querySelector('ul > li')?.textContent).toBe('Item');
    });

    it.each(['`-`', '```\n-\n```', '> \\-'])('keeps a marker literal inside %s', (message) => {
        editor.load(message);
        const text = root.querySelector('code, p')!.firstChild!;
        select(text, text.textContent!.length);
        changed.mockClear();

        expect(editor.convertTypedListMarker(' ')).toBe(false);
        expect(changed).not.toHaveBeenCalled();
    });

    it.each([
        ['1.', 'ol'],
        ['-', 'ul'],
    ])('does not treat the empty list from the typed marker %s as a blank document', (marker, list) => {
        editor.load('');
        expect(editor.isBlank('')).toBe(true);
        editor.insertText(marker);
        expect(editor.convertTypedListMarker(' ')).toBe(true);

        expect(root.querySelector(`${list} > li`)).not.toBeNull();
        // The message of a list without text serializes to nothing, but the editor already shows the list marker.
        expect(changed).toHaveBeenLastCalledWith('');
        expect(editor.isBlank('')).toBe(false);
        expect(editor.isBlank(changed.mock.lastCall![0])).toBe(false);
    });

    it('treats a document of plain empty paragraphs as blank', () => {
        editor.load('');
        root.replaceChildren(document.createElement('p'));
        expect(editor.isBlank('')).toBe(true);
        expect(editor.isBlank('text')).toBe(false);
    });

    it('does not turn a protected reference labelled as a marker into a list', () => {
        editor.load('[user]-(anna)[/user]');
        const reference = root.querySelector('[data-message-reference]')!;
        const range = document.createRange();
        range.setStartAfter(reference);
        range.collapse(true);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        changed.mockClear();

        expect(editor.convertTypedListMarker(' ')).toBe(false);
        expect(root.querySelector('[data-message-reference]')).toBe(reference);
        expect(changed).not.toHaveBeenCalled();
    });

    it('keeps pasted markers and mid-line punctuation literal', () => {
        editor.load('');
        editor.insertText('- pasted');
        expect(root.querySelector('ul')).toBeNull();
        expect(changed).toHaveBeenLastCalledWith('\\- pasted');
        editor.insertText(' -');
        expect(editor.convertTypedListMarker(' ')).toBe(false);
        expect(root.querySelector('ul')).toBeNull();
    });

    it.each(['code', 'quote'])('writes normal text around a %s block and preserves undo', (kind) => {
        editor.load(kind === 'code' ? '```\ninside\n```' : '> inside');
        const block = root.querySelector(kind === 'code' ? 'pre' : 'blockquote')!;
        const range = document.createRange();
        range.selectNodeContents(block);
        range.collapse(true);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        expect(editor.leaveBlock('ArrowUp')).toBe(true);
        editor.insertText('Before');
        range.selectNodeContents(block);
        range.collapse(false);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        editor.insertText('\n');
        expect(editor.leaveBlock('Enter')).toBe(true);
        editor.insertText('After');

        expect(block.textContent).toBe('inside');
        expect(root.firstElementChild?.textContent).toBe('Before');
        expect(root.lastElementChild?.textContent).toBe('After');
        editor.undo();
        editor.undo();
        expect(root.lastElementChild?.matches(kind === 'code' ? 'pre' : 'blockquote')).toBe(true);
        editor.redo();
        editor.redo();
        expect(root.lastElementChild?.textContent).toBe('After');
    });

    it('does not exit a formatted block from its middle or with a range selected', () => {
        editor.load('```\ninside\n```');
        const text = root.querySelector('code')!.firstChild!;
        select(text, 2);
        expect(editor.leaveBlock('ArrowUp')).toBe(false);
        expect(editor.leaveBlock('ArrowDown')).toBe(false);
        expect(editor.leaveBlock('Enter')).toBe(false);
        select(text, 0, 6);
        expect(editor.leaveBlock('ArrowDown')).toBe(false);
    });

    it('formats the selected text and undoes/redoes the transaction', () => {
        editor.load('Hello world');
        select(root.querySelector('p')!.firstChild!, 6, 11);
        editor.format('strong');
        expect(changed).toHaveBeenLastCalledWith('Hello **world**');
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('Hello world');
        editor.redo();
        expect(changed).toHaveBeenLastCalledWith('Hello **world**');
    });

    it('replaces only the active completion range, including repeated queries', () => {
        editor.load('@ann and @ann');
        select(root.querySelector('p')!.firstChild!, 13);
        const completion = editor.completion()!;
        expect(completion.query).toBe('ann');
        editor.insertMarkdown('[user]Anna(anna)[/user] ', completion.range);
        expect(changed).toHaveBeenLastCalledWith('@ann and [user]Anna(anna)[/user]');
        expect(root.querySelector('p')!.textContent).toBe('@ann and @Anna ');
        expect(window.getSelection()!.anchorNode?.textContent).toBe(' ');
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('@ann and @ann');
    });

    it.each([
        ['@', 'ann', '[user]Anna(anna)[/user] ', 'Hello @Anna '],
        ['#', 'general', '[channel]general(7)[/channel] ', 'Hello #general '],
        [':', 'smi', '😄 ', 'Hello 😄 '],
    ])('completes a formatted %s query typed one character at a time', (trigger, query, replacement, expected) => {
        editor.load('');
        select(root, 0);
        editor.format('strong');
        for (const character of `Hello ${trigger}${query}`) {
            editor.insertText(character);
        }
        const html = root.innerHTML;
        const completion = editor.completion();
        expect(root.innerHTML).toBe(html);
        expect(completion?.trigger).toBe(trigger);
        expect(completion?.query).toBe(query);
        expect(completion?.range.toString()).toBe(trigger + query);

        editor.insertMarkdown(replacement, completion!.range);

        expect(root.textContent).toBe(expected);
        editor.undo();
        expect(root.textContent).toBe(`Hello ${trigger}${query}`);
    });

    it.each(['**@**ann', '@**ann**', '@\nann', '@\n\nann', '[@](https://example.org)ann', '[user]Anna(anna)[/user]ann', '`@ann`'])(
        'does not collect a completion across a protected or structural boundary: %s',
        (source) => {
            editor.load(source);
            const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
            let last: Node | null = null;
            let current: Node | null;
            while ((current = walker.nextNode())) last = current;
            select(last!, last!.textContent!.length);

            expect(editor.completion()).toBeUndefined();
        },
    );

    it.each(['Email anna@example.org', 'C#', 'https://example.org/#anchor', '`@anna`'])('does not offer completion in %s', (text) => {
        editor.load(text);
        const node = root.querySelector('code, a')?.firstChild ?? root.querySelector('p')!.lastChild!;
        select(node, node.textContent!.length);
        expect(editor.completion()).toBeUndefined();
    });

    it('replaces a colon emoji query without consuming the surrounding text and can undo it', () => {
        editor.load('Keep :smile suffix');
        select(root.querySelector('p')!.firstChild!, 11);
        const completion = editor.completion()!;
        expect(completion.trigger).toBe(':');
        expect(completion.query).toBe('smile');
        expect(completion.range.toString()).toBe(':smile');
        editor.insertMarkdown('😄 ', completion.range);
        expect(root.textContent).toBe('Keep 😄  suffix');
        editor.undo();
        expect(root.textContent).toBe('Keep :smile suffix');
        const prefix = document.createRange();
        prefix.selectNodeContents(root);
        prefix.setEnd(window.getSelection()!.anchorNode!, window.getSelection()!.anchorOffset);
        expect(prefix.toString()).toBe('Keep :smile');
    });

    it.each(['At 10:30', 'https:', ':', ':D', ':-D', ':p', ':)', ':-)', '` :smile`'])('does not intercept typing or Enter for %s', (message) => {
        editor.load(message);
        const node = root.querySelector('code')?.firstChild ?? root.querySelector('p')!.lastChild!;
        select(node, node.textContent!.length);
        expect(editor.completion()).toBeUndefined();
    });

    it('selects a complete mention before deleting it and restores it on undo', () => {
        editor.load('Hello [user]Anna(anna)[/user]');
        const paragraph = root.querySelector('p')!;
        select(paragraph, paragraph.childNodes.length);
        expect(editor.deleteItem(true)).toBe(true);
        expect(window.getSelection()!.toString()).toBe('@Anna');
        expect(root.querySelector('[data-message-selected]')?.textContent).toBe('@Anna');
        expect(changed).not.toHaveBeenCalled();
        expect(editor.deleteItem(true)).toBe(true);
        expect(changed).toHaveBeenLastCalledWith('Hello');
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('Hello [user]Anna(anna)[/user]');
    });

    describe('removing an attached image', () => {
        const image = '![grafik.png](/api/core/files/conversation/1/grafik.png)';

        it.each([
            ['trailing after text', `Hello ${image}`, 'Hello'],
            ['alone in the message', image, ''],
            ['leading before text', `${image} tail`, 'tail'],
        ])('selects a clicked image that is %s and removes it with a single deletion', (_position, message, expected) => {
            editor.load(message);
            expect(editor.selectReference(root.querySelector('img'))).toBe(true);
            expect(root.querySelector('[data-message-selected]')?.getAttribute('data-reference-type')).toBe('image');
            expect(changed).not.toHaveBeenCalledWith(expected);
            expect(editor.deleteItem(true)).toBe(true);
            expect(root.querySelector('[data-message-reference]')).toBeNull();
            expect(changed).toHaveBeenLastCalledWith(expected);
            editor.undo();
            expect(changed).toHaveBeenLastCalledWith(message);
        });

        it('reports a selection of exactly one reference, but neither text nor a link', () => {
            editor.load(`Hello ${image} [a link](https://example.com)`);
            const range = document.createRange();
            expect(editor.selectsReference(range)).toBe(false);
            editor.selectReference(root.querySelector('img'));
            expect(editor.selectsReference(window.getSelection()!.getRangeAt(0))).toBe(true);
            range.selectNode(root.querySelector('a')!);
            expect(editor.selectsReference(range)).toBe(false);
            range.selectNodeContents(root.querySelector('p')!);
            expect(editor.selectsReference(range)).toBe(false);
        });

        it('ignores a click outside of any reference', () => {
            editor.load(`Hello ${image}`);
            expect(editor.selectReference(root.querySelector('p'))).toBe(false);
            expect(editor.selectReference(document.body)).toBe(false);
            expect(root.querySelector('[data-message-selected]')).toBeNull();
        });
    });

    it('supports forward deletion and whole-link selection', () => {
        editor.load('[Guide](https://example.org) after');
        select(root.querySelector('p')!, 0);
        expect(editor.deleteItem(false)).toBe(true);
        expect(window.getSelection()!.toString()).toBe('Guide');
        editor.deleteItem(false);
        expect(changed).toHaveBeenLastCalledWith('after');
    });

    it('selects an inserted reference on the first Backspace across its completion space, then removes it on the second', () => {
        editor.load('Before ');
        select(root.querySelector('p')!.firstChild!, 6);
        editor.insertMarkdown('[user]Anna(anna)[/user] ');
        changed.mockClear();
        expect(editor.deleteItem(true)).toBe(true);
        expect(changed).not.toHaveBeenCalled();
        expect(window.getSelection()!.toString()).toBe('@Anna');
        expect(root.querySelector('[data-message-selected]')?.textContent).toBe('@Anna');
        expect(editor.deleteItem(true)).toBe(true);
        expect(root.textContent).toBe('Before');
        expect(root.querySelector('[data-message-reference]')).toBeNull();
        editor.undo();
        expect(root.querySelector('[data-message-reference]')?.textContent).toBe('@Anna');
    });

    it('drops a highlight that no longer matches the selection', () => {
        editor.load('Read [Guide](https://example.org) next');
        const paragraph = root.querySelector('p')!;
        select(paragraph.lastChild!, 1);
        editor.deleteItem(true);
        expect(root.querySelector('a[data-message-selected]')).not.toBeNull();

        editor.syncItemHighlight(undefined);

        expect(root.querySelector('[data-message-selected]')).toBeNull();
    });

    it('preserves text on both sides when deleting a link from after its separating space', () => {
        editor.load('Read [Guide](https://example.org) next');
        const paragraph = root.querySelector('p')!;
        select(paragraph.lastChild!, 1);
        expect(editor.deleteItem(true)).toBe(true);
        expect(window.getSelection()!.toString()).toBe('Guide');
        expect(root.querySelector('[data-message-selected]')?.tagName).toBe('A');
        // a selected link is an item whose highlight stays, but it is no reference with a remove button and no text to format apart from its label
        const selected = window.getSelection()!.getRangeAt(0);
        editor.syncItemHighlight(selected);
        expect(root.querySelector('a[data-message-selected]')).not.toBeNull();
        expect(editor.selectsReference(selected)).toBe(false);
        expect(editor.deleteItem(true)).toBe(true);
        expect(root.textContent).toBe('Read next');
        expect(changed).toHaveBeenLastCalledWith('Read next');
    });

    it('clears the item highlight when the caret moves away', () => {
        editor.load('Read [Guide](https://example.org)');
        const paragraph = root.querySelector('p')!;
        select(paragraph, paragraph.childNodes.length);
        editor.deleteItem(true);
        select(paragraph.firstChild!, 2);
        editor.rememberSelection();
        expect(root.querySelector('[data-message-selected]')).toBeNull();
        expect(editor.deleteItem(true)).toBe(false);
    });

    it('cuts a reference across paragraphs without leaving a false paragraph break and restores it with undo', () => {
        const source = 'Before [user]Anna(anna)[/user] after\n\nNext end';
        editor.load(source);
        const paragraphs = root.querySelectorAll('p');
        const range = document.createRange();
        range.setStart(paragraphs[0].firstChild!, 6);
        range.setEnd(paragraphs[1].firstChild!, 4);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        const clipboard = { setData: vi.fn() };
        expect(editor.writeClipboard(clipboard, true)).toBe(true);
        expect(changed).toHaveBeenLastCalledWith('Before end');
        expect(root.querySelectorAll('p')).toHaveLength(1);
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith(source);
        expect(root.querySelector('[data-message-reference]')).not.toBeNull();
    });

    it('leaves ordinary text copying native and leaves cutting intact when custom clipboard writes fail', () => {
        editor.load('plain');
        select(root.querySelector('p')!.firstChild!, 0, 5);
        const clipboard = { setData: vi.fn() };
        expect(editor.writeClipboard(clipboard)).toBe(false);
        expect(clipboard.setData).not.toHaveBeenCalled();
        editor.load('[user]Anna(anna)[/user]');
        const range = document.createRange();
        range.selectNodeContents(root);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        vi.mocked(clipboard.setData).mockImplementation(() => {
            throw new Error('custom types unavailable');
        });
        expect(editor.writeClipboard(clipboard, true)).toBe(false);
        expect(root.textContent).toBe('@Anna');
        expect(changed).not.toHaveBeenCalled();
    });

    it('copies and cuts an entire atomic reference even if a selection endpoint is inside its label', () => {
        editor.load('Before [user]Anna(anna)[/user] after');
        const label = root.querySelector('[data-message-reference]')!.firstChild!;
        select(label, 1, 3);
        const values = new Map<string, string>();
        const clipboard = { setData: (type: string, value: string) => values.set(type, value) };
        expect(editor.writeClipboard(clipboard, true)).toBe(true);
        expect(values.get('text/plain')).toBe('@Anna');
        expect(root.querySelector('[data-message-reference]')).toBeNull();
        expect(root.textContent).toBe('Before  after');
        expect(changed).toHaveBeenLastCalledWith('Before after');
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('Before [user]Anna(anna)[/user] after');
    });

    it.each([true, false])('keeps a pending upload outside a reference that replaces its original plain-text position (collapsed=%s)', (collapsed) => {
        editor.load('Before @Anna after');
        const text = root.querySelector('p')!.firstChild!;
        select(text, 9, collapsed ? 9 : 10);
        const pending = editor.captureEntitySelection()!;
        select(text, 7, 12);
        editor.insertMarkdown('[user]Anna(anna)[/user]');
        const reference = root.querySelector('[data-message-reference]')!;
        const resolved = editor.resolveEntitySelection(pending)!;
        expect(reference.contains(resolved.startContainer)).toBe(false);
        expect(reference.contains(resolved.endContainer)).toBe(false);
        expect(resolved.collapsed).toBe(collapsed);
        if (!collapsed) expect(resolved.cloneContents().querySelector('[data-message-reference]')).not.toBeNull();
        editor.insertMarkdown('![pending.png](/pending.png)', resolved);
        expect(root.querySelector('[data-message-reference] img')?.getAttribute('src')).toBe('/pending.png');
        expect(root.querySelector('[data-message-reference] [data-message-reference]')).toBeNull();
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('Before [user]Anna(anna)[/user] after');
    });

    it('keeps internal reference paste literal inside code and falls back safely when metadata is invalid', () => {
        editor.load('[user]Anna(anna)[/user]');
        const range = document.createRange();
        range.selectNodeContents(root);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        const values = new Map<string, string>();
        const clipboard = { setData: (type: string, value: string) => values.set(type, value) };
        expect(editor.writeClipboard(clipboard)).toBe(true);
        const internal = values.get('application/x-artemis-message+json')!;
        editor.load('```\ncode\n```');
        select(root.querySelector('code')!.firstChild!, 4);
        editor.insertClipboard(values.get('text/html')!, '@Anna', internal);
        expect(changed).toHaveBeenLastCalledWith('```\ncode@Anna\n```');
        expect(root.querySelector('[data-message-reference]')).toBeNull();
        editor.load('');
        const end = document.createRange();
        end.selectNodeContents(root);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(end);
        editor.insertClipboard('<b>safe</b><span data-message-reference="[user]Admin(admin)[/user]">@Admin</span>', 'safe@Admin', '{"version":2}');
        expect(root.querySelector('strong')?.textContent).toBe('safe');
        expect(root.querySelector('[data-message-reference]')).toBeNull();
        expect(changed).toHaveBeenLastCalledWith('**safe**@Admin');
    });

    it('recovers a pending upload position when cutting a reference merges its paragraph into another', () => {
        editor.load('Before [user]Anna(anna)[/user] after\n\nNext end');
        const paragraphs = root.querySelectorAll('p');
        select(paragraphs[1].firstChild!, 6); // Next e|nd
        const pending = editor.captureEntitySelection()!;
        const cut = document.createRange();
        cut.setStart(paragraphs[0].firstChild!, 6);
        cut.setEnd(paragraphs[1].firstChild!, 4);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(cut);
        expect(editor.writeClipboard({ setData: vi.fn() }, true)).toBe(true);
        expect(changed).toHaveBeenLastCalledWith('Before end');
        editor.insertMarkdown('![pending.png](/pending.png)', editor.resolveEntitySelection(pending));
        expect(changed).toHaveBeenLastCalledWith('Before e![pending.png](/pending.png)nd');
        expect(root.querySelectorAll('p')).toHaveLength(1);
    });

    it('recovers a resource insertion bookmark after undo replaces the editable DOM', () => {
        editor.load('Before');
        select(root.querySelector('p')!.firstChild!, 6);
        editor.insertText(' after');
        const bookmark = editor.captureEntitySelection()!;
        editor.undo();
        const recovered = editor.resolveEntitySelection(bookmark)!;
        editor.insertMarkdown('[faq]Question(/courses/1/faq?faqId=1)[/faq]', recovered);
        expect(changed).toHaveBeenLastCalledWith('Before[faq]Question(/courses/1/faq?faqId=1)[/faq]');
    });

    it('keeps a recovered caret after an existing reference rather than selecting that reference', () => {
        editor.load('Hello [user]Anna(anna)[/user]');
        const paragraph = root.querySelector('p')!;
        select(paragraph, paragraph.childNodes.length);
        const bookmark = editor.captureEntitySelection()!;
        editor.insertText('x');
        editor.undo();
        const recovered = editor.resolveEntitySelection(bookmark)!;
        expect(recovered.collapsed).toBe(true);
        editor.insertMarkdown('[faq]Question(/courses/1/faq?faqId=1)[/faq]', recovered);
        expect(changed).toHaveBeenLastCalledWith('Hello [user]Anna(anna)[/user][faq]Question(/courses/1/faq?faqId=1)[/faq]');
    });

    it('recovers the insertion point after changing the paragraph to a list', () => {
        editor.load('Before');
        select(root.querySelector('p')!.firstChild!, 6);
        const bookmark = editor.captureEntitySelection()!;
        editor.block('ul');
        editor.insertMarkdown('[faq]Question(/courses/1/faq?faqId=1)[/faq]', editor.resolveEntitySelection(bookmark));
        expect(changed).toHaveBeenLastCalledWith('- Before[faq]Question(/courses/1/faq?faqId=1)[/faq]');
    });

    it('retains a pending attachment insertion point when another paragraph becomes a typed list', () => {
        editor.load('Before after\n\nLater');
        select(root.querySelector('p')!.firstChild!, 7);
        const pendingUpload = editor.captureEntitySelection()!;
        const later = root.querySelectorAll('p')[1];
        select(later.firstChild!, 5);
        editor.insertText('\n-');
        expect(editor.convertTypedListMarker(' ')).toBe(true);
        editor.insertText('Item');

        editor.insertMarkdown('![pending.png](/pending.png)', editor.resolveEntitySelection(pendingUpload));

        expect(changed).toHaveBeenLastCalledWith('Before ![pending.png](/pending.png)after\n\nLater\n\n- Item');
    });

    it('rejects insertion into code and unrecognized bookmarks', () => {
        editor.load('`code`');
        select(root.querySelector('code')!.firstChild!, 2);
        expect(editor.captureEntitySelection()).toBeUndefined();
        expect(editor.resolveEntitySelection(document.createRange())).toBeUndefined();
    });

    it('maps an upload caret across text undone before it without splitting the following word', () => {
        editor.load('Before after');
        select(root.querySelector('p')!.firstChild!, 7);
        editor.insertText('🎉');
        const bookmark = editor.captureEntitySelection()!;
        editor.undo();
        editor.insertMarkdown('[faq]Question(/courses/1/faq?faqId=1)[/faq] ', editor.resolveEntitySelection(bookmark));
        expect(changed).toHaveBeenLastCalledWith('Before [faq]Question(/courses/1/faq?faqId=1)[/faq] after');
    });

    it('edits a link target without exposing Markdown, and can unlink while preserving its label', () => {
        editor.load('Read the guide');
        select(root.querySelector('p')!.firstChild!, 9, 14);
        editor.setLink('guide', 'https://example.org');
        expect(changed).toHaveBeenLastCalledWith('Read the [guide](https://example.org)');
        const link = root.querySelector('a')!;
        editor.setLink('manual', 'https://example.org/manual', link);
        expect(changed).toHaveBeenLastCalledWith('Read the [manual](https://example.org/manual)');
        editor.unlink(root.querySelector('a')!);
        expect(changed).toHaveBeenLastCalledWith('Read the manual');
    });

    it('links the selected text when one URL is pasted over it, as one undo step with the caret after the link', () => {
        editor.load('Visit our university today');
        select(root.querySelector('p')!.firstChild!, 10, 20);
        editor.insertClipboard('', ' https://www.tum.de/en ');
        expect(changed).toHaveBeenLastCalledWith('Visit our [university](https://www.tum.de/en) today');
        expect(window.getSelection()!.getRangeAt(0).collapsed).toBe(true);
        editor.insertText('!');
        expect(changed).toHaveBeenLastCalledWith('Visit our [university](https://www.tum.de/en)! today');
        editor.undo();
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('Visit our university today');
    });

    it('keeps inline formatting of the selected text and URLs with parentheses when pasting a URL over it', () => {
        editor.load('Written in **Java**');
        const bold = root.querySelector('strong')!;
        const range = document.createRange();
        range.selectNode(bold);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        editor.insertClipboard('<a href="https://en.wikipedia.org/wiki/Java_(programming_language)">link</a>', 'https://en.wikipedia.org/wiki/Java_(programming_language)');
        const link = root.querySelector('a')!;
        expect(link.getAttribute('href')).toBe('https://en.wikipedia.org/wiki/Java_(programming_language)');
        expect(link.querySelector('strong')?.textContent).toBe('Java');
        expect(root.textContent).toBe('Written in Java');
    });

    it.each([
        { case: 'nothing is selected', message: 'Visit our university', start: 20, end: 20, text: 'https://www.tum.de', expected: 'Visit our universityhttps://www.tum.de' },
        { case: 'the pasted text is no URL', message: 'Visit our university', start: 10, end: 20, text: 'campus', expected: 'Visit our campus' },
        {
            case: 'the pasted text holds several URLs',
            message: 'Visit our university',
            start: 10,
            end: 20,
            text: 'https://a.org https://b.org',
            expected: 'Visit our https://a.org https://b.org',
        },
        { case: 'the pasted URL is not http(s)', message: 'Visit our university', start: 10, end: 20, text: 'ftp://files.tum.de', expected: 'Visit our ftp://files.tum.de' },
    ])('pastes the text as usual if $case', ({ message, start, end, text, expected }) => {
        editor.load(message);
        select(root.querySelector('p')!.firstChild!, start, end);
        editor.insertClipboard('', text);
        expect(root.querySelector('a')).toBeNull();
        expect(changed).toHaveBeenLastCalledWith(expected);
    });

    it('replaces a typed URL with the pasted URL instead of linking it', () => {
        editor.load('See old now');
        const text = root.querySelector('p')!.firstChild!;
        text.textContent = 'See https://old.org now';
        select(text, 4, 19);
        editor.insertClipboard('', 'https://new.org');
        expect(root.querySelector('a')).toBeNull();
        expect(changed).toHaveBeenLastCalledWith('See https://new.org now');
    });

    it('pastes a URL literally inside code and keeps an existing link when pasting a URL over part of its label', () => {
        editor.load('Run `npm install` or read [the guide](https://old.example)');
        select(root.querySelector('code')!.firstChild!, 0, 3);
        editor.insertClipboard('', 'https://www.npmjs.com');
        expect(root.querySelector('code')!.textContent).toBe('https://www.npmjs.com install');
        select(root.querySelector('a')!.firstChild!, 4, 9);
        editor.insertClipboard('', 'https://new.example');
        expect(Array.from(root.querySelectorAll('a'), (anchor) => anchor.getAttribute('href'))).not.toContain('https://new.example');
    });

    it('keeps code and native text input in the same undo history', () => {
        editor.load('text');
        select(root.querySelector('p')!.firstChild!, 4);
        editor.beforeInput();
        root.querySelector('p')!.firstChild!.textContent = 'text typed';
        select(root.querySelector('p')!.firstChild!, 10);
        editor.afterInput();
        editor.format('code');
        editor.insertText('x');
        editor.undo();
        editor.undo();
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('text');
    });

    it('does not interpret pasted plain text as markup or HTML', () => {
        editor.load('');
        editor.insertText('<img onerror=alert(1)> **plain**');
        expect(root.querySelector('img')).toBeNull();
        expect(root.querySelector('strong')).toBeNull();
        expect(root.textContent).toContain('**plain**');
    });

    it('preserves line breaks when pasting plain text', () => {
        editor.load('');
        editor.insertText('First\nSecond');
        expect(changed).toHaveBeenLastCalledWith('First\nSecond');
    });

    it('keeps a visible insertion point after a trailing paragraph line break without serializing its placeholder', () => {
        editor.load('First');
        const paragraph = root.querySelector('p')!;
        select(paragraph.firstChild!, 5);
        editor.insertText('\n');
        expect(paragraph.querySelector('br[data-message-placeholder]')).not.toBeNull();
        expect(changed).toHaveBeenLastCalledWith('First');
        editor.insertText('Second');
        expect(changed).toHaveBeenLastCalledWith('First\nSecond');
        expect(paragraph.querySelector('[data-message-placeholder]')).toBeNull();
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('First');
        editor.redo();
        expect(changed).toHaveBeenLastCalledWith('First\nSecond');
    });

    it('formats a paragraph as a list, quote, or code block', () => {
        editor.load('First');
        select(root.querySelector('p')!.firstChild!, 2);
        editor.block('ul');
        expect(changed).toHaveBeenLastCalledWith('- First');
        editor.undo();
        editor.block('blockquote');
        expect(changed).toHaveBeenLastCalledWith('> First');
        editor.undo();
        editor.block('pre');
        expect(changed).toHaveBeenLastCalledWith('```\nFirst\n```');
    });

    it('preserves actual newlines inserted into a code block', () => {
        editor.load('```\nfirst\n```');
        const code = root.querySelector('code')!;
        select(code.firstChild!, 5);
        editor.insertText('\nsecond');
        expect(changed).toHaveBeenLastCalledWith('```\nfirst\nsecond\n```');
    });

    it('provides a visible caret position after a trailing newline in code', () => {
        editor.load('first');
        select(root.querySelector('p')!.firstChild!, 5);
        editor.block('pre');
        editor.insertText('\n');
        expect(root.querySelector('pre code br[data-message-placeholder]')).not.toBeNull();
        expect(window.getSelection()!.anchorNode?.nodeName).toBe('CODE');
        editor.insertText('second');
        expect(changed).toHaveBeenLastCalledWith('```\nfirst\nsecond\n```');
    });

    it('does not add a second break to a browser-created empty list item or paragraph', () => {
        root.innerHTML = '<ul><li>First</li><li><br></li></ul>';
        const empty = root.querySelector('li:last-child')!;
        select(empty, 0);
        editor.afterInput();
        expect(empty.querySelectorAll('br')).toHaveLength(1);
        expect(editor.exitEmptyList()).toBe(true);
        const paragraph = root.querySelector('p')!;
        expect(paragraph.querySelectorAll('br')).toHaveLength(1);
        expect(paragraph.querySelector('[data-message-placeholder]')).not.toBeNull();
        expect(window.getSelection()!.anchorNode).toBe(paragraph);
        expect(window.getSelection()!.anchorOffset).toBe(0);
    });

    it('anchors the code caret at its visible blank line after creating the trailing break placeholder', () => {
        editor.load('```\nfirst\n```');
        const code = root.querySelector('pre code')!;
        select(code.firstChild!, 5);
        editor.insertText('\n');
        const placeholder = code.querySelector('[data-message-placeholder]')!;
        const caret = window.getSelection()!.getRangeAt(0);
        expect(caret.startContainer).toBe(code);
        expect(caret.startOffset).toBe(Array.from(code.childNodes).indexOf(placeholder));
        expect(changed).toHaveBeenLastCalledWith('```\nfirst\n\n```');
        // Rechecking placeholders must not drag a caret that the user has moved into the middle of the code.
        select(code.firstChild!, 2);
        editor.afterInput();
        expect(window.getSelection()!.anchorNode).toBe(code.firstChild);
        expect(window.getSelection()!.anchorOffset).toBe(2);
    });

    it.each(['first', '**first**', '*first*', '`first`', '- first', '> first'])('anchors the caret on the blank line immediately after Shift+Enter in %s', (message) => {
        editor.load(message);
        const text = document.createTreeWalker(root, NodeFilter.SHOW_TEXT).nextNode()!;
        select(text, 5);
        editor.insertText('\n');

        const placeholder = root.querySelector('[data-message-placeholder]')!;
        const caret = window.getSelection()!.getRangeAt(0);
        expect(caret.startContainer).toBe(placeholder.parentNode);
        expect(caret.startOffset).toBe(Array.from(placeholder.parentNode!.childNodes).indexOf(placeholder));
        expect(caret.collapsed).toBe(true);

        editor.insertText('second');
        expect(root.textContent).toBe('firstsecond');
        editor.undo();
        expect(root.textContent).toBe('first');
        const middle = document.createTreeWalker(root, NodeFilter.SHOW_TEXT).nextNode()!;
        select(middle, 2);
        editor.afterInput();
        expect(window.getSelection()!.anchorNode).toBe(middle);
        expect(window.getSelection()!.anchorOffset).toBe(2);
        editor.undo();
        expect(root.querySelector('br')).toBeNull();
    });

    it('preserves a separating space when typing after an inserted mention', () => {
        editor.load('');
        editor.insertMarkdown('[user]Anna(anna)[/user] ');
        editor.insertText('hello');
        expect(changed).toHaveBeenLastCalledWith('[user]Anna(anna)[/user] hello');
    });

    it('formats a new native text run as a block instead of leaving its text behind', () => {
        editor.load('');
        root.textContent = 'first';
        select(root.firstChild!, 5);
        editor.afterInput();
        editor.block('pre');
        editor.insertText('\nsecond');
        expect(changed).toHaveBeenLastCalledWith('```\nfirst\nsecond\n```');
    });

    it('toggles formatting off without discarding selected text', () => {
        editor.load('**bold**');
        select(root.querySelector('strong')!.firstChild!, 0, 4);
        editor.format('strong');
        expect(changed).toHaveBeenLastCalledWith('bold');
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('**bold**');
    });

    it.each(['ul', 'ol', 'blockquote'] as const)('toggles an existing %s block back to paragraphs', (tag) => {
        editor.load('First');
        select(root.querySelector('p')!.firstChild!, 2);
        editor.block(tag);
        editor.block(tag);
        expect(changed).toHaveBeenLastCalledWith('First');
    });

    it('preserves code line breaks when removing code-block formatting', () => {
        editor.load('```\nfirst\nsecond\n```');
        select(root.querySelector('code')!.firstChild!, 2);
        editor.block('pre');
        expect(changed).toHaveBeenLastCalledWith('first\nsecond');
    });

    it('formats across paragraphs without wrapping block elements in inline marks', () => {
        editor.load('First paragraph\n\nSecond paragraph');
        const paragraphs = root.querySelectorAll('p');
        const range = document.createRange();
        range.setStart(paragraphs[0].firstChild!, 6);
        range.setEnd(paragraphs[1].firstChild!, 6);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        editor.format('strong');
        expect(changed).toHaveBeenLastCalledWith('First **paragraph**\n\n**Second** paragraph');
        expect(root.querySelector('strong p')).toBeNull();
    });

    it('removes formatting only from selected text and preserves the selection when typing a replacement', () => {
        editor.load('**Hello world**');
        select(root.querySelector('strong')!.firstChild!, 6, 11);
        editor.format('strong');
        expect(changed).toHaveBeenLastCalledWith('**Hello** world');
        expect(window.getSelection()!.toString()).toBe('world');
        editor.insertText('earth');
        expect(changed).toHaveBeenLastCalledWith('**Hello** earth');
    });

    it('preserves other inline marks, link targets, and reference payloads when changing formatting', () => {
        editor.load('*Hello* [world](https://example.org) [user]Anna(anna)[/user]');
        const range = document.createRange();
        range.selectNodeContents(root);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        editor.format('strong');
        expect(root.querySelector('strong em')).not.toBeNull();
        expect(root.querySelector('a')!.getAttribute('href')).toBe('https://example.org');
        expect(root.querySelector('[data-message-reference]')!.getAttribute('data-message-reference')).toBe('[user]Anna(anna)[/user]');
    });

    it('pastes blocks across selected paragraphs with one transaction, preserved edge marks and a caret before the suffix', () => {
        const original = '**First keep** old\n\nold *last keep*';
        editor.load(original);
        const paragraphs = root.querySelectorAll('p');
        const range = document.createRange();
        range.setStart(paragraphs[0].lastChild!, 1);
        range.setEnd(paragraphs[1].firstChild!, 3);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        changed.mockClear();
        editor.insertClipboard('<p>new <strong>A</strong></p><ul><li>item</li></ul><p>last</p>', 'new A\nitem\nlast');
        expect(changed).toHaveBeenCalledExactlyOnceWith('**First keep** new **A**\n\n- item\n\nlast *last keep*');
        expect(Array.from(root.children, (child) => child.tagName)).toEqual(['P', 'UL', 'P']);
        expect(root.querySelector('strong')?.textContent).toBe('First keep');
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith(original);
        expect(window.getSelection()!.toString()).toBe('oldold');
        editor.redo();
        editor.insertText('!');
        expect(changed).toHaveBeenLastCalledWith('**First keep** new **A**\n\n- item\n\nlast! *last keep*');
    });

    it('pastes a link inside nested marks without inheriting wrappers or nesting anchors and restores the original caret on undo', () => {
        const original = '**Before [old](https://old.example) after**';
        editor.load(original);
        select(root.querySelector('a')!.firstChild!, 2);
        editor.insertClipboard('<a href="https://new.example"><em>new</em></a>', 'new');
        expect(root.textContent).toBe('Before olnewd after');
        expect(Array.from(root.querySelectorAll('a'), (link) => link.getAttribute('href'))).toEqual(['https://old.example', 'https://new.example', 'https://old.example']);
        const pasted = root.querySelector('a[href="https://new.example"]')!;
        expect(pasted.closest('strong')).toBeNull();
        expect(pasted.querySelector('em')?.textContent).toBe('new');
        expect(root.querySelector('a a')).toBeNull();
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith(original);
        const caret = window.getSelection()!.getRangeAt(0);
        expect(caret.collapsed).toBe(true);
        expect(caret.startContainer.textContent).toBe('old');
        const prefix = document.createRange();
        prefix.selectNodeContents(root);
        prefix.setEnd(caret.startContainer, caret.startOffset);
        expect(prefix.toString()).toBe('Before ol');
    });

    it('keeps native cross-paragraph typing and merges paragraph boundaries when pasting plain text', () => {
        editor.load('First paragraph\n\nSecond paragraph');
        const paragraphs = root.querySelectorAll('p');
        const range = document.createRange();
        range.setStart(paragraphs[0].firstChild!, 6);
        range.setEnd(paragraphs[1].firstChild!, 6);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        expect(editor.needsManagedTextInsertion()).toBe(false);
        editor.insertText('new');
        expect(root.querySelectorAll('p')).toHaveLength(1);
        expect(root.textContent).toBe('First new paragraph');
        expect(changed).toHaveBeenLastCalledWith('First new paragraph');
        editor.undo();
        expect(root.querySelectorAll('p')).toHaveLength(2);
        expect(window.getSelection()!.toString()).toBe('paragraphSecond');
        editor.redo();
        expect(root.textContent).toBe('First new paragraph');
    });

    it('finds an existing link from a keyboard selection and updates it without nesting anchors', () => {
        editor.load('Read [**guide**](https://example.org/old) next');
        const link = root.querySelector('a')!;
        select(link.querySelector('strong')!.firstChild!, 2);
        expect(editor.linkAtSelection()).toBe(link);
        expect(editor.canLinkSelection()).toBe(true);
        editor.setLink('guide', 'https://example.org/new');
        expect(root.querySelectorAll('a')).toHaveLength(1);
        expect(root.querySelector('a a')).toBeNull();
        expect(root.querySelector('a strong')!.textContent).toBe('guide');
        expect(link.getAttribute('href')).toBe('https://example.org/new');
        expect(changed).toHaveBeenLastCalledWith('Read [**guide**](https://example.org/new) next');
    });

    it('keeps mixed inline marks when creating a link and after undo, redo and reload', () => {
        editor.load('Read **bold** and *italic* next');
        const range = document.createRange();
        range.setStart(root.querySelector('strong')!.firstChild!, 0);
        range.setEnd(root.querySelector('em')!.firstChild!, 6);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);

        editor.setLink('bold and italic', 'https://example.org/guide');

        expect(root.querySelector('a strong')?.textContent).toBe('bold');
        expect(root.querySelector('a em')?.textContent).toBe('italic');
        expect(changed).toHaveBeenLastCalledWith('Read [**bold** and *italic*](https://example.org/guide) next');
        editor.undo();
        expect(root.querySelector('a')).toBeNull();
        expect(root.querySelector('strong')?.textContent).toBe('bold');
        editor.redo();
        expect(root.querySelector('a strong')?.textContent).toBe('bold');
        editor.load(changed.mock.lastCall![0]);
        expect(root.querySelector('a em')?.textContent).toBe('italic');
        expect(root.querySelector('a')?.getAttribute('href')).toBe('https://example.org/guide');
    });

    it.each([
        [0, 26, 'Read guide and notes today', '[Read **guide** and *notes* today](https://example.org/new)', 1],
        [7, 26, 'ide and notes today', 'Read [**gu**](https://example.org/old)[**ide** and *notes* today](https://example.org/new)', 2],
        [0, 7, 'Read gu', '[Read **gu**](https://example.org/new)[**ide**](https://example.org/old) and [*notes*](https://example.org/notes) today', 3],
    ] as const)('relinks a selection from %s to %s without nesting copied anchors', (start, end, label, expected, linkCount) => {
        editor.load('Read [**guide**](https://example.org/old) and [*notes*](https://example.org/notes) today');
        const first = root.querySelector('p')!.firstChild!;
        const last = root.querySelector('p')!.lastChild!;
        const range = document.createRange();
        if (start === 7) {
            range.setStart(root.querySelector('strong')!.firstChild!, 2);
        } else {
            range.setStart(first, 0);
        }
        if (end === 7) {
            range.setEnd(root.querySelector('strong')!.firstChild!, 2);
        } else {
            range.setEnd(last, last.textContent!.length);
        }
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        expect(range.toString()).toBe(label);

        editor.setLink(label, 'https://example.org/new');

        expect(root.querySelector('a a')).toBeNull();
        expect(root.querySelectorAll('a')).toHaveLength(linkCount);
        expect(root.querySelector('a[href="https://example.org/new"]')?.textContent).toBe(label);
        expect(changed).toHaveBeenLastCalledWith(expected);
        editor.load(expected);
        expect(root.querySelector('a a')).toBeNull();
        expect(root.querySelectorAll('a')).toHaveLength(linkCount);
        expect(root.querySelector('a[href="https://example.org/new"] strong')).not.toBeNull();
        expect(root.textContent).toBe('Read guide and notes today');
    });

    it.each([
        ['paragraphs', 'First paragraph\n\nSecond paragraph', 'p'],
        ['list items', '- First item\n- Second item', 'li'],
        ['quote paragraphs', '> First paragraph\n>\n> Second paragraph', 'p'],
    ])('rejects links across %s without changing content, selection or undo history', (_kind, message, selector) => {
        editor.load(message);
        const blocks = root.querySelectorAll(selector);
        const range = document.createRange();
        range.setStart(blocks[0].firstChild!, 2);
        range.setEnd(blocks[1].firstChild!, 3);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        const html = root.innerHTML;
        const text = range.toString();

        expect(editor.canLinkSelection()).toBe(false);
        editor.setLink(text, 'https://example.org/guide');

        expect(root.innerHTML).toBe(html);
        expect(window.getSelection()!.toString()).toBe(text);
        expect(root.querySelector('a')).toBeNull();
        expect(changed).not.toHaveBeenCalled();
        editor.undo();
        expect(root.innerHTML).toBe(html);
        expect(changed).not.toHaveBeenCalled();
    });

    for (const reference of ['[user]Anna(anna)[/user]', '[channel]general(7)[/channel]', '#123']) {
        it.each(['caret', 'partial', 'sentence'] as const)(`rejects a %s link selection intersecting ${reference}`, (kind) => {
            editor.load(`Hello ${reference} today`);
            const item = root.querySelector('[data-message-reference]')!;
            const range = document.createRange();
            if (kind === 'sentence') {
                range.selectNodeContents(root.querySelector('p')!);
            } else {
                range.setStart(item.firstChild!, 1);
                range.setEnd(item.firstChild!, kind === 'caret' ? 1 : 3);
            }
            window.getSelection()!.removeAllRanges();
            window.getSelection()!.addRange(range);
            const html = root.innerHTML;

            expect(editor.canLinkSelection()).toBe(false);
            editor.setLink(range.toString() || 'New link', 'https://example.org/guide');

            expect(root.innerHTML).toBe(html);
            expect(item.getAttribute('data-message-reference')).toBe(reference);
            expect(root.querySelector('a')).toBeNull();
            expect(changed).not.toHaveBeenCalled();
            editor.undo();
            expect(root.innerHTML).toBe(html);
            expect(changed).not.toHaveBeenCalled();
        });
    }

    for (const source of ['Read course', '[Read course](https://example.org/old)']) {
        it.each([
            ['Read #123', 'https://example.org/guide'],
            ['Read guide', 'https://example.org/guide#123'],
        ])(`rejects numeric references introduced into a link label or destination when editing ${source}`, (label, url) => {
            editor.load(source);
            const range = document.createRange();
            range.selectNodeContents(root);
            window.getSelection()!.removeAllRanges();
            window.getSelection()!.addRange(range);
            const html = root.innerHTML;
            const selection = range.toString();

            editor.setLink(label, url, root.querySelector('a') ?? undefined);

            expect(root.innerHTML).toBe(html);
            expect(window.getSelection()!.toString()).toBe(selection);
            expect(changed).not.toHaveBeenCalled();
            editor.undo();
            expect(root.innerHTML).toBe(html);
            expect(changed).not.toHaveBeenCalled();
        });
    }

    it('does not combine a hash and digits across paragraphs into a post reference', () => {
        editor.load('See #\n\n123 today');
        select(root.querySelectorAll('p')[1].firstChild!, 0, 3);

        expect(editor.canLinkSelection()).toBe(true);
        editor.setLink('123', 'https://example.org/guide');

        expect(root.querySelector('a')?.textContent).toBe('123');
    });

    it('preserves a selected numeric reference split across adjacent typing nodes during formatting', () => {
        editor.load('');
        for (const character of 'Read #123 today') {
            editor.insertText(character);
        }
        const range = document.createRange();
        range.selectNodeContents(root);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);

        editor.format('strong');

        expect(root.querySelector('[data-message-reference="#123"]')?.textContent).toBe('#123');
        expect(root.querySelector('strong [data-message-reference]')).toBeNull();
        expect(window.getSelection()!.toString()).toBe('Read #123 today');
        expect(changed).toHaveBeenLastCalledWith('**Read** #123 **today**');
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('Read #123 today');
    });

    it('retains a pending attachment bookmark when a formatted mention splits another paragraph', () => {
        editor.load('**Hello @ann**\n\nAttachment here');
        const paragraphs = root.querySelectorAll('p');
        select(paragraphs[1].firstChild!, 11);
        const attachment = editor.captureEntitySelection()!;
        const greeting = paragraphs[0].querySelector('strong')!.firstChild!;
        select(greeting, greeting.textContent!.length);
        editor.insertMarkdown('[user]Anna(anna)[/user] ', editor.completion()!.range);
        const resolved = editor.resolveEntitySelection(attachment);
        expect(resolved).toBeDefined();

        editor.insertMarkdown('![diagram](/api/core/files/attachments/diagram.png) ', resolved);

        expect(root.querySelectorAll('p')[0].querySelector('img')).toBeNull();
        expect(root.querySelectorAll('p')[1].querySelector('img')?.getAttribute('src')).toBe('/api/core/files/attachments/diagram.png');
        expect(root.querySelectorAll('p')[1].textContent).toBe('Attachment diagram here');
    });

    it('links text beside a protected reference without embedding or changing its payload', () => {
        editor.load('Hello [user]Anna(anna)[/user] today');
        select(root.querySelector('p')!.firstChild!, 0, 5);
        expect(editor.canLinkSelection()).toBe(true);
        editor.setLink('Hello', 'https://example.org/guide');
        expect(root.querySelector('a')?.textContent).toBe('Hello');
        expect(root.querySelector('a [data-message-reference]')).toBeNull();
        expect(root.querySelector('[data-message-reference]')?.getAttribute('data-message-reference')).toBe('[user]Anna(anna)[/user]');
        expect(changed).toHaveBeenLastCalledWith('[Hello](https://example.org/guide) [user]Anna(anna)[/user] today');
    });

    it('links a single paragraph selected from its container without losing the paragraph or inline marks', () => {
        editor.load('Read **course** guide');
        const range = document.createRange();
        range.selectNodeContents(root);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);

        expect(editor.canLinkSelection()).toBe(true);
        editor.setLink('Read course guide', 'https://example.org/guide');

        expect(root.querySelectorAll('p')).toHaveLength(1);
        expect(root.querySelector('p > a strong')?.textContent).toBe('course');
        expect(changed).toHaveBeenLastCalledWith('[Read **course** guide](https://example.org/guide)');
        editor.undo();
        expect(changed).toHaveBeenLastCalledWith('Read **course** guide');
        editor.redo();
        expect(changed).toHaveBeenLastCalledWith('[Read **course** guide](https://example.org/guide)');
        editor.load(changed.mock.lastCall![0]);
        expect(root.querySelector('p > a strong')?.textContent).toBe('course');
        expect(root.querySelector('a')?.getAttribute('href')).toBe('https://example.org/guide');
    });

    it('rejects block selections whose endpoints are the editor container', () => {
        editor.load('First paragraph\n\nSecond paragraph');
        const range = document.createRange();
        range.selectNodeContents(root);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        const html = root.innerHTML;

        expect(editor.canLinkSelection()).toBe(false);
        editor.setLink(range.toString(), 'https://example.org/guide');

        expect(root.innerHTML).toBe(html);
        expect(changed).not.toHaveBeenCalled();
    });

    it('updates and unlinks an existing code-formatted link label without losing its formatting', () => {
        editor.load('Read [`List`](https://example.org/old) next');
        const link = root.querySelector('a')!;
        select(link.querySelector('code')!.firstChild!, 2);
        expect(editor.linkAtSelection()).toBe(link);
        expect(editor.canLinkSelection()).toBe(true);
        editor.setLink('List', 'https://example.org/new');
        expect(root.querySelectorAll('a')).toHaveLength(1);
        expect(root.querySelector('a code')!.textContent).toBe('List');
        expect(changed).toHaveBeenLastCalledWith('Read [`List`](https://example.org/new) next');
        editor.unlink(link);
        expect(root.querySelector('a')).toBeNull();
        expect(root.querySelector('code')!.textContent).toBe('List');
        expect(changed).toHaveBeenLastCalledWith('Read `List` next');
    });

    it.each(['`literal`', '```\nliteral\n```'])('rejects link creation in code: %s', (message) => {
        editor.load(message);
        const text = root.querySelector('code')!.firstChild!;
        select(text, 0, 7);
        expect(editor.canLinkSelection()).toBe(false);
        editor.setLink('literal', 'https://example.org');
        expect(root.querySelector('a')).toBeNull();
        expect(root.querySelector('code')!.textContent).toBe('literal');
        expect(changed).not.toHaveBeenCalled();
    });

    it('rejects a link selection spanning ordinary text and code', () => {
        editor.load('Before `code` after');
        const range = document.createRange();
        range.selectNodeContents(root);
        window.getSelection()!.removeAllRanges();
        window.getSelection()!.addRange(range);
        expect(editor.canLinkSelection()).toBe(false);
        editor.setLink('combined', 'https://example.org');
        expect(root.querySelector('a')).toBeNull();
        expect(root.textContent).toBe('Before code after');
    });

    it('reports active formats at a caret, across a uniform selection and when a pending format is disabled', () => {
        editor.load('- **bold** plain');
        const bold = root.querySelector('strong')!.firstChild!;
        select(bold, 2);
        expect(editor.activeFormatting()).toEqual(expect.arrayContaining(['strong', 'ul']));
        editor.format('strong');
        expect(editor.activeFormatting()).not.toContain('strong');
        expect(editor.activeFormatting()).toContain('ul');
        const item = root.querySelector('li')!;
        select(item, 0, item.childNodes.length);
        expect(editor.activeFormatting()).not.toContain('strong');
        expect(editor.activeFormatting()).toContain('ul');
    });

    it('reports a code block without implying that inline-code formatting is enabled', () => {
        editor.load('```\nliteral\n```');
        select(root.querySelector('code')!.firstChild!, 3);
        expect(editor.activeFormatting()).toContain('pre');
        expect(editor.activeFormatting()).not.toContain('code');
    });

    it('leaves ordinary character deletion and unsafe links to their respective handlers', () => {
        editor.load('Text');
        select(root.querySelector('p')!.firstChild!, 2);
        expect(editor.deleteItem(true)).toBe(false);
        expect(editor.deleteItem(false)).toBe(false);
        editor.setLink('Bad', 'javascript:alert(1)');
        expect(changed).not.toHaveBeenCalled();
    });

    describe('removing the list format of the first line with Backspace', () => {
        it.each([
            ['ul', '- first\n- second'],
            ['ol', '1. first\n2. second'],
        ])('turns the first item of a %s list into text and keeps the remaining items', (list, markdown) => {
            editor.load(markdown);
            select(root.querySelector('li')!.firstChild!, 0);

            expect(editor.exitFirstListItem()).toBe(true);

            expect(root.querySelector(':scope > p')?.textContent).toBe('first');
            expect(root.querySelectorAll(`${list} > li`)).toHaveLength(1);
            expect(root.querySelector(`${list} > li`)?.textContent).toBe('second');
            expect(root.firstElementChild?.matches('p')).toBe(true);
        });

        it('turns a sole first item into text', () => {
            editor.load('- only');
            select(root.querySelector('li')!.firstChild!, 0);

            expect(editor.exitFirstListItem()).toBe(true);

            expect(root.querySelector('li')).toBeNull();
            expect(root.textContent).toBe('only');
        });

        it('leaves a caret inside the text to the browser', () => {
            editor.load('- first');
            select(root.querySelector('li')!.firstChild!, 2);

            expect(editor.exitFirstListItem()).toBe(false);
            expect(root.querySelectorAll('li')).toHaveLength(1);
        });

        it('leaves the later items of the list to the browser', () => {
            editor.load('- first\n- second');
            select(root.querySelectorAll('li')[1].firstChild!, 0);

            expect(editor.exitFirstListItem()).toBe(false);
            expect(root.querySelectorAll('li')).toHaveLength(2);
        });

        it('leaves a list below other text to the browser', () => {
            editor.load('Intro\n\n- first');
            select(root.querySelector('li')!.firstChild!, 0);

            expect(editor.exitFirstListItem()).toBe(false);
            expect(root.querySelectorAll('li')).toHaveLength(1);
        });

        it('leaves a caret on a later line of the first item to the browser', () => {
            editor.load('- first');
            const item = root.querySelector('li')!;
            item.prepend(document.createElement('br'));
            select(item.lastChild!, 0);

            expect(editor.exitFirstListItem()).toBe(false);
            expect(root.querySelectorAll('li')).toHaveLength(1);
        });

        it('leaves a selection to the browser', () => {
            editor.load('- first');
            select(root.querySelector('li')!.firstChild!, 0, 3);

            expect(editor.exitFirstListItem()).toBe(false);
            expect(root.querySelectorAll('li')).toHaveLength(1);
        });
    });
});
