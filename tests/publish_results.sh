#!/bin/bash
# Puts the directory $1 as the zip $2 on the draft release "ci-results" (replacing an older one of that name): CI's
# screenshots and logs, readable through the releases API where Actions artifacts are not. Needs GH_TOKEN and REPO.
set -euo pipefail
dir=$1
name=$2
[ -d "$dir" ] || { echo "no $dir"; exit 0; }
rm -f "/tmp/$name"
(cd "$dir" && zip -qr "/tmp/$name" .)
id=$(gh api "repos/$REPO/releases" --jq '.[] | select(.tag_name=="ci-results") | .id' | head -1)
[ -n "$id" ] || id=$(gh api -X POST "repos/$REPO/releases" -f tag_name=ci-results -f name="CI results" -F draft=true --jq .id)
for a in $(gh api "repos/$REPO/releases/$id/assets" --jq ".[] | select(.name==\"$name\") | .id"); do
    gh api -X DELETE "repos/$REPO/releases/assets/$a"
done
curl -sSf -X POST -H "Authorization: Bearer $GH_TOKEN" -H "Content-Type: application/zip" \
    --data-binary "@/tmp/$name" "https://uploads.github.com/repos/$REPO/releases/$id/assets?name=$name" > /dev/null
echo "uploaded $name ($(du -h "/tmp/$name" | cut -f1)) to the draft release ci-results"
