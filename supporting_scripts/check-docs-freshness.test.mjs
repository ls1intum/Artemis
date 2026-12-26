import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { copyFileSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { after, before, describe, it } from 'node:test';
import {
    affectedScreenshots,
    byPath,
    changedFiles,
    globProblems,
    globRegex,
    globsOf,
    impact,
    ownersOf,
    pathsOfLines,
    pathsOfNameStatusZ,
    referencesOf,
    reviewedOn,
    select,
    selectionJson,
    selectionMarkdown,
    splitOutsideQuotes,
} from './check-docs-freshness.mjs';

// The matchers decide what the checks see, so a scan that stopped matching would report a clean tree.

const ok = '---\ntitle: x\nlast_reviewed: 2026-11-03\n---\nText\n';
const front = (globs) => `---\ntitle: x\nglobs: ${globs}\nlast_reviewed: 2026-11-03\n---\nText\n`;
const tracked = () => ['src/main/a/b.ts'];

const scratch = mkdtempSync(join(tmpdir(), 'check-docs-freshness-'));
after(() => rmSync(scratch, { recursive: true, force: true }));

describe('reviewedOn', () => {
    it('reads the date and names what is missing or malformed', () => {
        assert.equal(reviewedOn(ok).date, '2026-11-03');
        assert.equal(reviewedOn('---\ntitle: x\n---\nText\n').reason, 'has no last_reviewed in its front matter');
        assert.equal(reviewedOn('Text only\n').reason, 'has no front matter');
        assert.match(reviewedOn('---\nlast_reviewed: 03.11.2026\n---\n').reason, /not a date/);
        assert.equal(reviewedOn("---\nlast_reviewed: '2026-11-03'\n---\n").date, '2026-11-03');
    });

    it('checks the calendar', () => {
        assert.equal(reviewedOn('---\nlast_reviewed: 2026-02-29\n---\n').date, null);
        assert.equal(reviewedOn('---\nlast_reviewed: 2024-02-29\n---\n').date, '2024-02-29');
        assert.equal(reviewedOn('---\nlast_reviewed: 20261103\n---\n').date, null, 'only YYYY-MM-DD is a date');
    });
});

describe('referencesOf', () => {
    it('collects inline code outside fences, and the class of Class.method()', () => {
        const spans = referencesOf('See `src/main/Foo.java` and `FooService.run()`.\n```\n`Hidden`\n```\n');
        assert.ok(spans.has('src/main/Foo.java') && spans.has('FooService'));
        assert.ok(!spans.has('Hidden'));
    });
});

describe('ownersOf', () => {
    const owners = '* @a\n/documentation/docs/admin @b @c\n/documentation/docs/admin/x.mdx @d # comment\n*.png @e\n';

    it('lets the last matching pattern win', () => {
        assert.deepEqual(ownersOf('README.md', owners), ['@a']);
        assert.deepEqual(ownersOf('documentation/docs/admin/y.mdx', owners), ['@b', '@c']);
        assert.deepEqual(ownersOf('documentation/docs/admin/x.mdx', owners), ['@d']);
        assert.deepEqual(ownersOf('documentation/docs/admin/a.png', owners), ['@e']);
    });
});

describe('globsOf', () => {
    it('reads a one-line list with quoted and unquoted items', () => {
        assert.deepEqual(globsOf(front('[a/**,  \'b/*.ts\' , "c/?"]')), { patterns: ['a/**', 'b/*.ts', 'c/?'], reason: null });
        assert.deepEqual(globsOf(front("['a/b,c.ts', d/*]")).patterns, ['a/b,c.ts', 'd/*']);
        assert.deepEqual(splitOutsideQuotes('a, \'b,c\', "d,e"'), ['a', " 'b,c'", ' "d,e"']);
    });

    it('treats the key as optional and rejects empty and block lists', () => {
        assert.deepEqual(globsOf(ok), { patterns: [], reason: null });
        assert.match(globsOf(front('[]')).reason, /empty/);
        assert.match(globsOf('---\nglobs:\n  - a/**\n---\n').reason, /one-line/);
    });
});

describe('globProblems', () => {
    it('accepts a pattern that matches a tracked file', () => {
        assert.deepEqual(globProblems(front('[src/main/**]'), tracked), []);
    });

    for (const bad of ['/src/**', 'src/../x', '!src/**', 'src/main/a!b.ts', 'src/{main}/**', 'src/main/z/**']) {
        it(`rejects ${bad}`, () => {
            assert.equal(globProblems(front(`[${bad}]`), tracked).length, 1);
        });
    }
});

describe('globRegex', () => {
    const matches = (pattern, path) => globRegex(pattern).test(path);

    it('lets ** span zero or more segments', () => {
        assert.ok(matches('src/**/x.ts', 'src/x.ts') && matches('src/**/x.ts', 'src/a/b/x.ts'));
        assert.ok(matches('**/x.ts', 'x.ts') && matches('**/x.ts', 'a/b/x.ts'));
        assert.ok(matches('dir/**', 'dir/a/b.ts') && !matches('dir/**', 'dir2/x'));
    });

    it('keeps * and ? within one segment', () => {
        assert.ok(matches('src/*.ts', 'src/x.ts') && !matches('src/*.ts', 'src/a/x.ts'));
        assert.ok(matches('a/*/b', 'a/x/b') && !matches('a/*/b', 'a//b'));
        assert.ok(matches('src/?.ts', 'src/a.ts') && !matches('src/?.ts', 'src/ab.ts') && !matches('a?b', 'a/b'));
        assert.ok(matches('src/?.ts', 'src/\u{1f600}.ts'), '? is one character, also above U+FFFF');
        assert.ok(matches('a**b', 'axyb') && !matches('a**b', 'a/b'), '** inside a segment is *');
    });

    it('lets wildcards match names that start with a dot', () => {
        assert.ok(matches('src/*', 'src/.env') && matches('**/ci.yml', '.github/workflows/ci.yml'));
    });

    it('takes every other character literally', () => {
        assert.ok(matches('src/[ab].ts', 'src/[ab].ts') && !matches('src/[ab].ts', 'src/a.ts'));
        assert.ok(matches('src/{a,b}.ts', 'src/{a,b}.ts') && !matches('src/{a,b}.ts', 'src/a.ts'));
        assert.ok(matches('x+y(z)|w$^.ts', 'x+y(z)|w$^.ts') && !matches('src/x.ts', 'src/xxts'));
        assert.ok(!matches('src/X.ts', 'src/x.ts'), 'patterns are case sensitive');
    });
});

describe('changed paths', () => {
    it('reads a --files-from file: renames, blank lines, and spaces that belong to the path', () => {
        assert.deepEqual(pathsOfLines(['a.ts', 'old.ts\tnew.ts', ' ']), ['a.ts', 'old.ts', 'new.ts']);
        assert.deepEqual(pathsOfLines(['a b.ts ', '']), ['a b.ts ']);
    });

    it('reads git diff --name-status -z, which never quotes', () => {
        assert.deepEqual(pathsOfNameStatusZ('M\0caf\u{e9}.ts\0R087\0old.ts\0new.ts\0A\0b.ts\0'), ['caf\u{e9}.ts', 'old.ts', 'new.ts', 'b.ts']);
    });

    it('reads a --files-from file with -z as git diff --name-status -z output', () => {
        const file = join(scratch, 'changed.z');
        writeFileSync(file, 'M\0caf\u{e9}.ts\0R100\0a\nb.ts\0c.ts\0');
        assert.deepEqual(changedFiles({ filesFrom: file, z: true }), ['caf\u{e9}.ts', 'a\nb.ts', 'c.ts']);
        writeFileSync(file, 'caf\u{e9}.ts\r\nold.ts\tnew.ts\r\n\r\n');
        assert.deepEqual(changedFiles({ filesFrom: file }), ['caf\u{e9}.ts', 'old.ts', 'new.ts']);
    });
});

describe('select', () => {
    const texts = {
        'documentation/docs/g.mdx': front('[src/main/webapp/app/lecture/**]'),
        'documentation/docs/m.mdx': ok,
        'documentation/docs/t.mdx': 'See `FooService` for details.\n',
        'documentation/docs/e.mdx': ok,
        'documentation/docs/developer/feature-usage-catalogue.mdx': front('[src/**]'),
    };
    const manifest = { screenshots: [{ pages: ['m.mdx'], source: ['src/main/webapp/app/exam'] }] };
    const changed = [
        'src/main/webapp/app/lecture/x.ts',
        'src/main/webapp/app/exam/x.ts',
        'src/main/webapp/app/examination/x.ts',
        'src/main/java/FooService.java',
        'documentation/docs/e.mdx',
        'build.gradle',
    ];
    const picked = select(changed, 8, texts, manifest);

    it('selects a page by each of its sources', () => {
        assert.deepEqual(picked.changed, [...changed].sort());
        assert.deepEqual(picked.pages['documentation/docs/g.mdx'], [{ path: 'src/main/webapp/app/lecture/x.ts', source: 'globs', via: 'src/main/webapp/app/lecture/**' }]);
        assert.deepEqual(
            picked.pages['documentation/docs/m.mdx'],
            [{ path: 'src/main/webapp/app/exam/x.ts', source: 'manifest', via: 'src/main/webapp/app/exam' }],
            'the prefix ends at a segment',
        );
        assert.deepEqual(picked.pages['documentation/docs/t.mdx'], [{ path: 'src/main/java/FooService.java', source: 'mentions', via: 'FooService' }]);
        assert.deepEqual(picked.pages['documentation/docs/e.mdx'], [{ path: 'documentation/docs/e.mdx', source: 'edited', via: 'documentation/docs/e.mdx' }]);
    });

    it('never selects a generated page', () => {
        assert.ok(!('documentation/docs/developer/feature-usage-catalogue.mdx' in picked.pages));
    });

    it('lists the paths below src/main/ that no page claims', () => {
        assert.deepEqual(picked.unmatched, ['src/main/webapp/app/examination/x.ts']);
        const markdown = selectionMarkdown(select(['src/main/a.ts', 'src/main/b.ts', 'src/main/c.ts', 'src/main/d.ts'], 8, {}, {}), 8);
        assert.ok(markdown.includes('`a.ts`, `b.ts`, `c.ts`, `d.ts`'), 'every unclaimed file is named');
    });

    it('warns above the cap only', () => {
        assert.ok(!picked.overCap && select(changed, 3, texts, manifest).overCap && !select(changed, 4, texts, manifest).overCap);
    });

    it('claims every changed file of a class name that a page mentions', () => {
        const twins = ['src/main/java/a/FooService.java', 'src/main/java/b/FooService.java'];
        const result = select(twins, 8, texts, {});
        assert.deepEqual(
            result.pages['documentation/docs/t.mdx'].map((reason) => reason.path),
            twins,
        );
        assert.deepEqual(result.unmatched, []);
        assert.deepEqual(impact(twins, texts)['documentation/docs/t.mdx'], twins);
    });

    it('prints the selection as JSON with the keys the skill reads', () => {
        const json = selectionJson(picked, 8);
        assert.deepEqual(JSON.parse(json).pages['documentation/docs/e.mdx'], [{ path: 'documentation/docs/e.mdx', source: 'edited', via: 'documentation/docs/e.mdx' }]);
        assert.deepEqual(Object.keys(JSON.parse(json)), ['changed', 'max_pages', 'over_cap', 'pages', 'unmatched']);
        const accented = selectionJson(select(['src/main/caf\u{e9}.ts'], 8, {}, {}), 8);
        assert.deepEqual(JSON.parse(accented).unmatched, ['src/main/caf\u{e9}.ts']);
    });
});

describe('affectedScreenshots', () => {
    const shots = [{ image: 'student/a.png', source: ['app/editor', 'en/course.json'] }];

    it('lists an image whose source file or directory changed', () => {
        assert.deepEqual(affectedScreenshots(['app/editor/form/view.html'], [...shots, { image: 'manual.png' }]), shots);
        assert.deepEqual(affectedScreenshots(['en/course.json'], shots), shots);
    });

    it('ignores test files, similar directory names and images that changed too', () => {
        assert.deepEqual(affectedScreenshots(['app/editors/test.ts', 'app/editor/view.spec.ts'], shots), []);
        assert.deepEqual(affectedScreenshots(['en/course.json', 'documentation/docs/student/a.png'], shots), []);
    });
});

describe('byPath', () => {
    it('orders paths segment by segment', () => {
        assert.deepEqual(['a-b/x', 'a/b/c', 'a.b', 'a/b'].sort(byPath), ['a/b', 'a/b/c', 'a-b/x', 'a.b']);
    });
});

describe('the command line', () => {
    const tree = join(scratch, 'tree');
    const manifest = join(tree, 'documentation', 'screenshots', 'manifest.json');
    const run = (...args) =>
        spawnSync(process.execPath, [join(tree, 'supporting_scripts', 'check-docs-freshness.mjs'), ...args, '--files-from', 'changed.z', '-z'], { cwd: tree, encoding: 'utf8' });

    before(() => {
        mkdirSync(join(tree, 'supporting_scripts'), { recursive: true });
        mkdirSync(join(tree, 'documentation', 'docs'), { recursive: true });
        mkdirSync(join(tree, 'documentation', 'screenshots'), { recursive: true });
        copyFileSync(join(import.meta.dirname, 'check-docs-freshness.mjs'), join(tree, 'supporting_scripts', 'check-docs-freshness.mjs'));
        writeFileSync(join(tree, 'documentation', 'docs', 'page.mdx'), front('[src/main/webapp/app/caf\u{e9}/**]'));
        writeFileSync(join(tree, 'changed.z'), 'M\0src/main/webapp/app/caf\u{e9}/a.ts\0A\0src/main/other.ts\0');
    });

    it('reads the pages of the tree that the script sits in, without git', () => {
        writeFileSync(manifest, '{}');

        const { status, stdout, stderr } = run('--select', '--json');

        assert.equal(status, 0, stderr);
        const selection = JSON.parse(stdout);
        assert.deepEqual(Object.keys(selection.pages), ['documentation/docs/page.mdx']);
        assert.deepEqual(selection.unmatched, ['src/main/other.ts']);
    });

    it('fails without a report when the screenshot manifest is missing', () => {
        rmSync(manifest, { force: true });

        const { status, stdout } = run('--select');

        assert.notEqual(status, 0);
        assert.equal(stdout, '');
    });

    it('fails without a report when the base of --unreviewed does not exist', () => {
        const { status, stdout } = run('--unreviewed', '--base', 'no-such-revision');

        assert.notEqual(status, 0);
        assert.equal(stdout, '');
    });
});
