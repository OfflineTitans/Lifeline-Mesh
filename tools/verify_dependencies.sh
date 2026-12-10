#!/bin/sh
# Checks that every pinned dependency/plugin really exists in the repository it is resolved from.
# Needs internet + curl.  Usage:  sh tools/verify_dependencies.sh          (check)
#                                 sh tools/verify_dependencies.sh --list   (just print what would be checked, offline)
# Exit code 0 = everything found, 1 = something missing (the missing coordinate is printed).
cd "$(dirname "$0")/.." || exit 1
GOOGLE=https://dl.google.com/android/maven2          # same content as maven.google.com
CENTRAL=https://repo1.maven.org/maven2
PORTAL=https://plugins.gradle.org/m2

coords=$(grep -ho '"[A-Za-z0-9._-]*:[A-Za-z0-9._-]*:[0-9][A-Za-z0-9._-]*"' app/build.gradle.kts | tr -d '"' | sort -u)
plugins="com.android.application:8.5.2:google org.jetbrains.kotlin.android:1.9.24:portal com.google.devtools.ksp:1.9.24-1.0.20:portal"

if [ "$1" = "--list" ]; then
    echo "$coords"; for p in $plugins; do echo "plugin $p"; done; exit 0
fi

fail=0
check() { # base group artifact version
    path=$(echo "$2" | tr . /)
    url="$1/$path/$4/$3-$4.pom"
    if curl -fsI -m 20 "$url" > /dev/null 2>&1; then echo "OK       $2:$3:$4   ($1)"; return 0; fi
    return 1
}
for c in $coords; do
    g=${c%%:*}; rest=${c#*:}; a=${rest%%:*}; v=${rest#*:}
    check "$GOOGLE" "$g" "$a" "$v" || check "$CENTRAL" "$g" "$a" "$v" || { echo "MISSING  $c"; fail=1; }
done
for p in $plugins; do
    id=${p%%:*}; rest=${p#*:}; v=${rest%%:*}; repo=${rest#*:}
    base=$PORTAL; [ "$repo" = google ] && base=$GOOGLE
    check "$base" "$id" "$id.gradle.plugin" "$v" || { echo "MISSING  plugin $id:$v"; fail=1; }
done
[ $fail -eq 0 ] && echo "All pinned coordinates exist." || echo "Some coordinates are missing: see MISSING lines (docs/DEPENDENCY_VERIFICATION.md lists alternatives)."
exit $fail
