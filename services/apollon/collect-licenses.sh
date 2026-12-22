#!/bin/sh
# Copy the notices of Go and the exact module versions linked into the converter.
set -eu
out=$1
collect() (
    cd "$1"
    files=$(find . -type f \( -iname 'LICENSE*' -o -iname 'NOTICE*' -o -iname 'COPYING*' \
        -o -iname 'PATENTS' -o -iname 'COPYRIGHT' -o -iname 'AUTHORS' \) ! -name '*.go')
    test -n "$files" || { echo "No license in $1" >&2; exit 1; }
    echo "$files" | while IFS= read -r file; do
        mkdir -p "$out/$2/$(dirname "$file")"
        cp "$file" "$out/$2/$file"
    done
)
collect "$(go env GOROOT)" Go
modules=$(go list -mod=readonly -deps -f '{{if .Module}}{{if not .Module.Main}}{{.Module.Dir}}{{end}}{{end}}' . | sort -u)
echo "$modules" | while IFS= read -r module; do
    [ -z "$module" ] || collect "$module" "${module#"$(go env GOMODCACHE)"/}"
done
