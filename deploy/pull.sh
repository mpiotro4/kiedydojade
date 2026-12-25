#!/bin/bash
# For an archive kept in a folder on the server (ARCHIVE_REMOTE=/root/kiedy-archive). Run on your own computer:
# downloads the new files, checks them, and only then removes them from the server to free its disk.
#   deploy/pull.sh root@server ~/kiedy-dane
set -euo pipefail
host=${1:?usage: pull.sh <user@server> <local folder> [folder on the server]}
dest=${2:?usage: pull.sh <user@server> <local folder> [folder on the server]}
remote=${3:-/root/kiedy-archive}

mkdir -p "$dest"
rsync -az "$host:$remote/" "$dest/"

md5_of() { if command -v md5sum >/dev/null; then md5sum <"$1" | cut -d' ' -f1; else md5 -q "$1"; fi; }   # macOS: md5
taken=()
while IFS= read -r marker; do
    file=${marker%.sent}.csv.gz
    [ -f "$dest/$file" ] || continue
    sum=$(md5_of "$dest/$file")
    if [ "$sum" != "$(awk '{print $NF}' "$dest/$marker")" ]; then
        echo "$file does not match its checksum, left on the server" >&2
        continue
    fi
    taken+=("$sum ${marker%.sent}")
done < <(cd "$dest" && find . -path './2*' -name '*.sent' | sed 's|^\./||')

# remove on the server only what is here and intact; the .taken marker tells archive.sh not to make the file again
if [ ${#taken[@]} -gt 0 ]; then
    # the checksum again on the server: a file written anew since the download stays
    printf '%s\n' "${taken[@]}" | ssh "$host" "cd '$remote' && while read -r sum f; do
        if [ -f \"\$f.csv.gz\" ] && [ \"\$(md5sum <\"\$f.csv.gz\" | cut -d' ' -f1)\" = \"\$sum\" ]; then
            rm \"\$f.csv.gz\" && touch \"\$f.taken\"
        fi
    done"
fi
echo "done: data in $dest"
