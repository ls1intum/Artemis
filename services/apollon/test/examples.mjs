// Class diagrams of the same sizes as the conversion benchmark. Count nodes and edges.
export function classDiagram(size) {
    if (![20, 35, 50].includes(size)) throw new RangeError('Choose 20, 35 or 50 elements');
    const count = Math.floor(size / 2);
    const columns = Math.ceil(Math.sqrt(count));
    const nodes = Array.from({ length: count }, (_, i) => ({
        id: 'class-' + i,
        type: 'class',
        width: 215,
        height: 132,
        measured: { width: 215, height: 132 },
        position: { x: (i % columns) * 310, y: Math.floor(i / columns) * 225 },
        data: {
            name: 'Entity' + i,
            attributes: [
                { id: 'a' + i, name: '- id: UUID' },
                { id: 'b' + i, name: '- name: String' },
            ],
            methods: [{ id: 'm' + i, name: '+ validate(): bool' }],
        },
    }));
    const edges = [];
    function connect(a, b) {
        const horizontal = b === a + 1;
        edges.push({
            id: 'edge-' + edges.length,
            source: nodes[a].id,
            target: nodes[b].id,
            type: ['ClassBidirectional', 'ClassAggregation', 'ClassUnidirectional', 'ClassComposition'][edges.length % 4],
            sourceHandle: horizontal ? 'right' : 'bottom',
            targetHandle: horizontal ? 'left' : 'top',
            data: { points: [] },
        });
    }
    for (let i = 1; i < count; i++) connect(i % columns ? i - 1 : i - columns, i);
    for (let i = columns - 1; edges.length < size - count; i += columns) connect(i, i + columns);
    return { id: 'benchmark-' + size, title: 'Example', version: '4.1.0', type: 'ClassDiagram', nodes, edges, assessments: {} };
}

export const activityDiagram = {
    id: 'workflow',
    version: '4.1.0',
    type: 'ActivityDiagram',
    title: 'Ordering',
    assessments: {},
    nodes: ['Review order', 'Ship order'].map((name, i) => ({
        id: 'action-' + i,
        type: 'activity',
        position: { x: i * 250, y: 0 },
        width: 170,
        height: 130,
        measured: { width: 170, height: 130 },
        data: { name },
    })),
    edges: [{ id: 'flow', type: 'ActivityControlFlow', source: 'action-0', target: 'action-1', sourceHandle: 'right', targetHandle: 'left', data: { points: [] } }],
};
