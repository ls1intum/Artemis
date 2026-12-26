import type { SidebarsConfig } from '@docusaurus/plugin-content-docs';

const sidebars: SidebarsConfig = {
    default: [
        'intro',
        'setup',
        'system-design',
        {
            type: 'category',
            label: 'Contributing',
            items: ['development-process', 'reviewer-guidelines', 'work-with-ai', 'open-source'],
        },
        {
            type: 'category',
            label: 'Coding and Design Guidelines',
            link: {
                type: 'doc',
                id: 'guidelines/index',
            },
            items: [
                {
                    type: 'category',
                    label: 'Client Guidelines',
                    items: [
                        'guidelines/client-development',
                        'guidelines/client-colors-and-sizes',
                        'guidelines/client-theming',
                        'guidelines/client-tests',
                        'guidelines/tum-aet-ui-kit',
                        {
                            type: 'doc',
                            label: 'TUM AET UI component reference',
                            id: 'tum-aet-ui',
                        },
                    ],
                },
                {
                    type: 'category',
                    label: 'Server Guidelines',
                    items: [
                        'guidelines/server-development',
                        'guidelines/rest-api',
                        'guidelines/security',
                        'guidelines/websocket',
                        'guidelines/server-tests',
                        'guidelines/database',
                        'guidelines/entity-ownership',
                        'guidelines/database-migration-consolidation',
                        'guidelines/caching',
                        'guidelines/distributed-data',
                        'guidelines/performance',
                        'guidelines/criteria-builder',
                    ],
                },
                {
                    type: 'category',
                    label: 'General Guidelines',
                    items: ['guidelines/dead-code', 'guidelines/documentation', 'guidelines/language', 'guidelines/terminology'],
                },
            ],
        },
        {
            type: 'category',
            label: 'Local Development',
            items: [
                'local-user-management',
                'docker-compose',
                'docker-debugging',
                'mailpit-setup',
                'keycloak-saml2-setup',
                'keycloak-oidc-setup',
                'local-moodle-setup-for-lti',
                'weaviate-setup',
            ],
        },
        {
            type: 'category',
            label: 'Builds, Testing and CI',
            items: [
                'builds-and-dependencies',
                'local-database-tests',
                'e2e-testing-playwright',
                'e2e-testing-iris',
                'client-style-comparison',
                'test-servers',
                'nightly-ci',
                'code-quality-analysis',
                'eager-loading-report',
            ],
        },
        {
            type: 'category',
            label: 'APIs and Features',
            items: ['openapi', 'agent-access', 'exam-summary-pdf', 'feature-usage', 'feature-usage-catalogue'],
        },
        {
            type: 'category',
            label: 'AI Services',
            items: [
                'ai-pipelines',
                'spring-ai',
                'deimos',
                {
                    type: 'category',
                    label: 'Hyperion',
                    items: ['hyperion/consistency-check', 'hyperion/quiz-generation', 'hyperion/worker-modules'],
                },
            ],
        },
        {
            type: 'category',
            label: 'Security',
            items: ['security-assurance', 'threat-models', 'best-practices'],
        },
        'glossary',
    ],
};

export default sidebars;
