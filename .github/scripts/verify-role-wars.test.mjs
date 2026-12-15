import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { strToU8, zipSync } from 'fflate';
import { verifyArchive } from './verify-role-wars.mjs';

test('dedicated agent requires its runner configuration, logging rules and release inventory', (t) => {
    const dir = mkdtempSync(join(tmpdir(), 'role-war-'));
    t.after(() => rmSync(dir, { recursive: true, force: true }));
    const war = join(dir, 'agent.war');
    const classes = 'WEB-INF/classes/';
    const pkg = classes + 'de/tum/cit/aet/artemis/';
    const entries = Object.fromEntries(
        [
            'META-INF/NOTICE',
            classes + 'logback-spring.xml',
            classes + 'logback/message-converters.xml',
            pkg + 'core/config/CrlfEscapingMessageConverter.class',
            pkg + 'core/config/WorkerDistributedDataConfiguration.class',
            pkg + 'core/service/distributed/redisson/RedisClientNameCustomizer.class',
            pkg + 'buildagent/service/BuildJobExecutionService.class',
            pkg + 'buildagent/BuildAgentApplication.class',
            classes + 'config/application-k8s.yml',
        ].map((name) => [name, strToU8('fixture')]),
    );
    function verify(sbom, universal) {
        writeFileSync(war, zipSync(entries));
        return verifyArchive(war, 'buildagent', sbom, universal);
    }
    const { size } = verify(false);
    assert.throws(() => verify(false, { size }), /exceeds the limit/);
    assert.throws(() => verify(true), /missing .*server-sbom/);
    const server = classes + 'sbom/server-sbom.json';
    entries[server] = strToU8('{"components":[]}');
    assert.throws(() => verify(true), /empty inventory/);
    entries[server] = strToU8('{"components":[{"name":"fixture"}]}');
    assert(verify(true).size > size);
    assert.throws(() => verify(false), /unexpected inventory/);
    entries['WEB-INF/lib/openai-java-1.jar'] = strToU8('unrelated');
    assert.throws(() => verify(true), /unexpected .*openai-java/);
    delete entries['WEB-INF/lib/openai-java-1.jar'];
    const queryIndex = classes + 'META-INF/artemis/static-queries.csv';
    entries[queryIndex] = strToU8('core queries');
    assert.throws(() => verify(true), /unexpected .*static-queries/);
    delete entries[queryIndex];
    delete entries[classes + 'config/application-k8s.yml'];
    assert.throws(() => verify(true), /missing .*application-k8s/);
});

test('core carries the same optional static query index as the universal executable', (t) => {
    const dir = mkdtempSync(join(tmpdir(), 'role-war-'));
    t.after(() => rmSync(dir, { recursive: true, force: true }));
    const classes = 'WEB-INF/classes/';
    const pkg = classes + 'de/tum/cit/aet/artemis/';
    const common = [
        'META-INF/NOTICE',
        classes + 'static/index.html',
        classes + 'logback-spring.xml',
        classes + 'logback/message-converters.xml',
        pkg + 'core/config/CrlfEscapingMessageConverter.class',
    ];
    function makeWar(role, index) {
        const names =
            role === 'universal'
                ? [pkg + 'core/ApplicationWebXml.class', pkg + 'buildagent/service/BuildJobExecutionService.class', pkg + 'hyperion/service/worker/HyperionWorkloadService.class']
                : [pkg + 'CoreApp.class', classes + 'prompts/hyperion/variants/plan_quiz.st', pkg + 'core/service/llm/OpenAiResponsesChatModel.class'];
        const entries = Object.fromEntries([...common, ...names].map((name) => [name, strToU8('fixture')]));
        if (role === 'universal') entries[classes + 'padding'] = new Uint8Array(1024);
        if (index !== undefined) entries[classes + 'META-INF/artemis/static-queries.csv'] = strToU8(index);
        const war = join(dir, role + '.war');
        writeFileSync(war, zipSync(entries, { level: 0 }));
        return war;
    }
    function verify(universalIndex, coreIndex) {
        const universal = verifyArchive(makeWar('universal', universalIndex), 'universal', false);
        return verifyArchive(makeWar('core', coreIndex), 'core', false, universal);
    }
    assert.doesNotThrow(() => verify(undefined, undefined));
    assert.doesNotThrow(() => verify('query a', 'query a'));
    assert.throws(() => verify('query a', undefined), /static query index/);
    assert.throws(() => verify(undefined, 'query a'), /static query index/);
    assert.throws(() => verify('query a', 'query b'), /static query index/);
});
