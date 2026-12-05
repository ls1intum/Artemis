#!/bin/sh
# Copy redistribution notices from the exact versions linked into this binary, preserving relative
# paths so references in gopuml's NOTICE resolve (themes, embedded fonts and standard library).
set -eu
out=$1
mkdir -p "$out"
cp LICENSE "$out"
cp -R notices "$out"
collect() (
    cd "$1"
    test -s LICENSE
    destination="$out/$2"
    find . -type f \( -iname 'LICENSE' -o -iname 'LICENSE.txt' -o -iname 'LICENSE-*' \
        -o -iname 'NOTICE' -o -iname 'NOTICE.txt' -o -iname 'COPYING*' \
        -o -iname 'ATTRIB' -o -iname 'PATENTS' -o -iname 'COPYRIGHT' -o -iname 'AUTHORS' \) | while IFS= read -r file; do
        mkdir -p "$destination/$(dirname "$file")"
        cp "$file" "$destination/$file"
    done
)
collect "$(go env GOROOT)" Go
go list -deps -f '{{if .Module}}{{if not .Module.Main}}{{.Module.Dir}}{{end}}{{end}}' . | sort -u > /tmp/linked-modules
while IFS= read -r module; do
    [ -z "$module" ] || collect "$module" "${module#"$(go env GOMODCACHE)"/}"
done < /tmp/linked-modules
