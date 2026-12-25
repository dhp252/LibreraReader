#!/usr/bin/env bash
# Two devices, one WebDAV server, the app's own sync code, no phone. See README.md.
#   ./sync-lab/run.sh                      the written scenarios, then 300 random ones
#   ./sync-lab/run.sh --runs 2000          more random ones (--from N: other ones)
#   ./sync-lab/run.sh --replay FILE        one scenario, step by step
#   ./sync-lab/run.sh --watch [--every 5]  looks at your real sync folder, read only
# APP_SRC=<another checkout>/app/src/main/java tries other app code with the same lab.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
app="${APP_SRC:-$here/../app/src/main/java}"
lib="$here/build/lib"
mkdir -p "$lib"

# the versions of gradle/libs.versions.toml; the android jar only compiles the app's screens
for jar in \
  com/google/android/android/4.1.1.4/android-4.1.1.4 \
  xpp3/xpp3/1.1.4c/xpp3-1.1.4c \
  com/squareup/okhttp3/okhttp/3.12.6/okhttp-3.12.6 \
  com/squareup/okio/okio/1.17.6/okio-1.17.6 \
  io/github/rburgst/okhttp-digest/3.1.1/okhttp-digest-3.1.1 \
  org/json/json/20231013/json-20231013; do
  file="$lib/$(basename "$jar").jar"
  [ -s "$file" ] || { curl -fsSL --retry 6 --retry-all-errors --retry-delay 3 -o "$file.part" "https://repo1.maven.org/maven2/$jar.jar" && mv "$file.part" "$file"; }
done

args=()
for a in "$@"; do
  # paths are given from where you stand, the lab runs in its own folder
  if [ -f "$a" ]; then a="$(cd "$(dirname "$a")" && pwd)/$(basename "$a")"; fi
  args+=("$a")
done
case " $* " in
  *" --replay "* | *" --watch "* | *" --seed "*) ;;
  *) args=(--scenarios scenarios --known known.txt ${args[@]+"${args[@]}"}) ;;
esac

# file names of books: a UTF-8 locale this machine has
utf8="$(locale -a 2>/dev/null | grep -i -m1 -E '^(C|en_US)\.utf-?8$' || true)"
export LC_ALL="${utf8:-C.UTF-8}"
classes="$(mktemp -d "${TMPDIR:-/tmp}/sync-lab-classes.XXXXXX")"
trap 'find "$classes" -delete' EXIT
cd "$here"
javac -encoding UTF-8 -proc:none -nowarn -XDignore.symbol.file -Xprefer:source -implicit:class -d "$classes" -cp "$lib/*" \
  -sourcepath "stubs:$app" src/synclab/*.java src/com/foobnix/webdav/LabDevice.java 2>&1 | { grep -v -e "^Note:" -e "^Picked up" || true; }
java -XX:TieredStopAtLevel=1 -cp "$classes:$lib/*" synclab.Lab ${args[@]+"${args[@]}"}
