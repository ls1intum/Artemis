// lint-staged starts the commands of different globs at the same time, so the globs do not overlap: each file gets one glob, whose
// commands run one after another. Oxlint lints the TypeScript, ESLint the Angular templates (the .html files and the inline
// templates of components), and Prettier formats last.
const oxlint = 'oxlint --type-aware --fix --no-error-on-unmatched-pattern';
const eslint = 'eslint --fix --no-warn-ignored';
const prettier = 'prettier --write';

module.exports = {
    'src/main/webapp/**/*.ts': [oxlint, eslint, prettier],
    'src/main/webapp/**/*.html': [eslint, prettier],
    'src/test/javascript/**/*.ts': [oxlint, prettier],
    'src/test/javascript/**/*.html': [prettier],
    'src/test/!(javascript)/**/*.{ts,html}': [prettier],
    'src/{main/webapp,test}/**/*.{json,js,css}': [prettier],
    'src/{main,test}/java/**/*.java': ['bash ./supporting_scripts/quality/linting.sh'],
};
