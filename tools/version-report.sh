#!/usr/bin/env bash
# Version report: compares every entry of the Gradle version catalog with the newest stable
# version in the registries (Maven Central, Gradle Plugin Portal) and writes a Markdown table.
#   tools/version-report.sh --catalog <toml> --out <md> [--metadata-dir <dir>] [--resolved <file>]
# --metadata-dir: read maven-metadata.xml below <dir> instead of the network (tests).
# --resolved:     read resolved versions from this file instead of running gradle dependencies.
# Exit code 0 even if something is outdated or not retrievable; 2 on wrong usage.
# Uses only bash, awk, sed, sort, curl.
set -euo pipefail

usage() {
  echo "usage: version-report.sh --catalog <toml> --out <md> [--metadata-dir <dir>] [--resolved <file>]" >&2
  exit 2
}

catalog="" out="" metadata_dir="" resolved=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --catalog) [ "$#" -ge 2 ] || usage; catalog=$2; shift 2 ;;
    --out) [ "$#" -ge 2 ] || usage; out=$2; shift 2 ;;
    --metadata-dir) [ "$#" -ge 2 ] || usage; metadata_dir=$2; shift 2 ;;
    --resolved) [ "$#" -ge 2 ] || usage; resolved=$2; shift 2 ;;
    *) usage ;;
  esac
done
[ -n "$catalog" ] && [ -n "$out" ] || usage
[ -f "$catalog" ] || { echo "version-report.sh: catalog not found: $catalog" >&2; exit 2; }

root=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# Catalog as tab-separated records:
#   V <key> <value>                    [versions]
#   L <name> <group:artifact> <version or empty>   [libraries]
#   P <name> <plugin id> <version or empty>        [plugins]
#   R <key>                            version key referenced by a library or plugin
awk '
  function val(s, key,   re) {
    re = key "[ \t]*=[ \t]*\"[^\"]*\""
    if (match(s, re)) { s = substr(s, RSTART, RLENGTH); sub(/^[^"]*"/, "", s); sub(/"$/, "", s); return s }
    return ""
  }
  /^[ \t]*#/ || /^[ \t]*$/ { next }
  /^[ \t]*\[/ { section = $0; gsub(/[][ \t]/, "", section); next }
  {
    line = $0
    name = line; sub(/[ \t]*=.*/, "", name); gsub(/[ \t"]/, "", name)
    if (section == "versions") {
      v = line; sub(/^[^=]*=[ \t]*/, "", v)
      if (v ~ /^"/) { sub(/^"/, "", v); sub(/".*$/, "", v) } else { v = val(v, "strictly"); if (v == "") v = val(line, "require") }
      versions[name] = v; order[++n] = name
      next
    }
    if (section == "libraries" || section == "plugins") {
      ref = val(line, "version\\.ref")
      ver = (ref != "") ? "@" ref : val(line, "version")
      if (ref != "") used[ref] = 1
      if (section == "libraries") {
        coord = val(line, "module")
        if (coord == "") { g = val(line, "group"); a = val(line, "name"); coord = g ":" a }
        entries[++m] = "L\t" name "\t" coord "\t" ver
      } else {
        entries[++m] = "P\t" name "\t" val(line, "id") "\t" ver
      }
    }
  }
  END {
    for (i = 1; i <= n; i++) print "V\t" order[i] "\t" versions[order[i]]
    for (i = 1; i <= m; i++) {
      split(entries[i], f, "\t")
      v = f[4]
      if (v ~ /^@/) v = versions[substr(v, 2)]
      print f[1] "\t" f[2] "\t" f[3] "\t" v
    }
    for (k in used) print "R\t" k
  }
' "$catalog" > "$work/catalog.tsv"

# Resolved versions for entries without catalog version (BOM).
if [ -n "$resolved" ]; then
  cp "$resolved" "$work/resolved.txt"
else
  : > "$work/resolved.txt"
  projects=(:app)
  [ -f "$root/perf/build.gradle.kts" ] && projects+=(:perf)
  for p in "${projects[@]}"; do
    for c in runtimeClasspath testRuntimeClasspath; do
      (cd "$root" && ./gradlew -q "$p:dependencies" --configuration "$c") >> "$work/resolved.txt" 2>/dev/null \
        || echo "version-report.sh: gradle dependencies failed for $p $c" >&2
    done
  done
fi

# Resolved version of <g>:<a>: last version of the first line containing the coordinate.
resolve() {
  awk -v coord="$1" '
    {
      i = index($0, coord)
      if (i == 0) next
      rest = substr($0, i + length(coord))
      if (rest != "" && rest !~ /^[: \t]/) next   # other artifact with the same prefix
      if (index(rest, "-> ") > 0) { v = rest; sub(/.*-> /, "", v) }
      else if (rest ~ /^:/) { v = substr(rest, 2) }
      else next
      gsub(/ \((\*|c|n)\)/, "", v); sub(/[ \t]+$/, "", v)
      print v; exit
    }
  ' "$work/resolved.txt"
}

# Newest stable version from a maven-metadata.xml given as path or URL; empty if not retrievable.
newest_stable() {
  local rel=$1 xml
  if [ -n "$metadata_dir" ]; then
    [ -f "$metadata_dir/$rel" ] || return 0
    xml=$(cat "$metadata_dir/$rel")
  else
    xml=$(curl -fsS --max-time 20 "$2/$rel" 2>/dev/null) || return 0
  fi
  printf '%s\n' "$xml" | awk '
    {
      s = $0
      while (match(s, /<version>[^<]*<\/version>/)) {
        v = substr(s, RSTART + 9, RLENGTH - 19)
        s = substr(s, RSTART + RLENGTH)
        if (tolower(v) !~ /(alpha|beta|rc|cr|snapshot|dev|[-.]m[0-9]+)/) print v
      }
    }
  ' | sort -V | tail -n 1
}

central=https://repo1.maven.org/maven2
portal=https://plugins.gradle.org/m2

{
  echo "# Versionsbericht $(date +%F)"
  echo
  echo "| Eintrag | Koordinate | Verwendet | Neueste stabile | Stand |"
  echo "|---|---|---|---|---|"
  while IFS=$'\t' read -r kind name coord version; do
    case "$kind" in
      L)
        group=${coord%%:*}; artifact=${coord#*:}
        latest=$(newest_stable "${group//.//}/$artifact/maven-metadata.xml" "$central")
        ;;
      P)
        latest=$(newest_stable "${coord//.//}/$coord.gradle.plugin/maven-metadata.xml" "$portal")
        ;;
      *) continue ;;
    esac
    shown=$version state=""
    if [ -z "$version" ]; then
      bom=$(resolve "$coord")
      if [ -z "$bom" ]; then
        shown="–"; state="nicht aufgelöst"
      else
        version=$bom; shown="$bom (BOM)"
      fi
    fi
    if [ -z "$state" ]; then
      if [ -z "$latest" ]; then
        state="nicht abrufbar"
      elif [ "$(printf '%s\n%s\n' "$version" "$latest" | sort -V | tail -n 1)" = "$version" ]; then
        state="aktuell"
      else
        state="veraltet"
      fi
    fi
    echo "| $name | $coord | $shown | ${latest:-–} | $state |"
  done < "$work/catalog.tsv"
  echo
  echo "## Von Hand zu prüfen"
  echo
  while IFS=$'\t' read -r kind key value _; do
    [ "$kind" = "V" ] || continue
    awk -F'\t' -v k="$key" '$1 == "R" && $2 == k { found = 1 } END { exit !found }' "$work/catalog.tsv" \
      || echo "- $key = $value"
  done < "$work/catalog.tsv"
} > "$work/report.md"

mkdir -p "$(dirname "$out")"
cp "$work/report.md" "$out"
