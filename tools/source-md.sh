#!/usr/bin/env bash
# Writes where the source of a build is, from the licenses/source.txt the build generates (name,
# repository, commit, licence; tab-separated), to ship beside the APK.
#   tools/source-md.sh app/build/coreData/licenses/source.txt > SOURCE.md
# Fails when a commit is unknown: a build from a modified tree has no source to point to.
set -euo pipefail

echo "# Source of this build"
echo
awk -F '\t' '
  $3 == "" { print "no commit for " $1 ": the tree differs from any commit" > "/dev/stderr"; bad = 1; next }
  { printf "- %s (%s): %s/tree/%s\n", $1, $4, $2, $3 }
  END { exit bad }
' "$1"
