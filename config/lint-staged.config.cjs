module.exports = {
    'src/{main/webapp,test}/**/*.{json,js,ts,css,html}': ['prettier --write'],
    // Oxlint lints the TypeScript, ESLint the Angular templates: the .html files and the inline templates of components.
    'src/{main/webapp,test/javascript}/**/*.ts': ['oxlint --type-aware --fix --no-error-on-unmatched-pattern'],
    'src/main/webapp/**/*.{ts,html}': ['eslint --fix --no-warn-ignored'],
    'src/{main,test}/java/**/*.java': ['bash ./supporting_scripts/quality/linting.sh'],
};
