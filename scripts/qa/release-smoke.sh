#!/usr/bin/env bash
# Test a finished JAR, not the classes cached by its build. Online Gradle / offline game.
set -euo pipefail
qa=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
root=$(cd -- "$qa/../.." && pwd -P)
usage() { printf '%s\n' "Usage: bash $0 --mc VERSION --loader VERSION --fabric-api VERSION --jar JAR --baritone-jar JAR [--optional-mod ID=JAR ...] [--offline]"; }
error() { printf '%s\n' "$*" >&2; exit 2; }
binary() {
    local p
    p=$(realpath -e -- "$1") || return 2
    [[ -f $p && $p == *.jar && $p != *-sources.jar ]] || { printf 'Not a binary jar: %s\n' "$p" >&2; return 2; }
    printf '%s\n' "$p"
}
mc= loader= api= jar= baritone=
optional_ids=() optional_jars=() gradle_args=()
while (($#)); do
    case $1 in
        --mc) mc=${2:?expected an exact Minecraft version}; shift 2;;
        --loader) loader=${2:?expected a loader version}; shift 2;;
        --fabric-api) api=${2:?expected a Fabric API version}; shift 2;;
        --jar) jar=$(binary "${2:?expected a release jar}"); shift 2;;
        --baritone-jar) baritone=$(binary "${2:?expected Baritone API Fabric jar}"); shift 2;;
        --optional-mod)
            arg=${2:?expected modid=jar}; id=${arg%%=*}
            [[ $arg == *=* && $id =~ ^[a-z][a-z0-9_-]{1,63}$ ]] || error "Invalid mod ID or JAR: $arg"
            case $id in stashroute|baritone|minecraft|fabric-api|fabricloader) error "Not optional: $id";; esac
            for seen in "${optional_ids[@]}"; do [[ $seen != "$id" ]] || error "Duplicate optional mod: $id"; done
            optional_ids+=("$id"); optional_jars+=("$(binary "${arg#*=}")"); shift 2;;
        --offline) gradle_args+=(--offline); shift;;
        --help|-h) usage; exit;;
        *) usage >&2; error "Unknown option: $1";;
    esac
done
# The release matrix owns the list of exact targets; don't recreate a second allowlist here.
python3 - "$root/gradle/compatibility.json" "$mc" <<'PY'
import json, sys
with open(sys.argv[1], encoding="utf-8") as f:
    games = json.load(f)["games"]
if sys.argv[2] not in games:
    sys.exit(f"Unknown release-smoke target {sys.argv[2]!r}; choose one of {', '.join(games)}")
PY
[[ $loader && $api && $jar && $baritone ]] || { usage >&2; exit 2; }
command -v bwrap >/dev/null || error 'Private game runtime requires bubblewrap and working user namespaces.'

umask 077
stage=$(mktemp -d /tmp/stashroute-qa-XXXXXXXX)
printf 'StashRoute release QA stage: %s\n' "$stage"
cleanup() {
    local status=$? actual
    actual=$(realpath -e -- "$stage") || return "$status"
    if [[ $actual == "$stage" && $stage =~ ^/tmp/stashroute-qa-[a-zA-Z0-9]{8}$ ]]; then
        # Gradle and the sandboxed game run synchronously. No retained worlds/profiles.
        rm -rf -- "$stage"
    else
        printf 'Refusing to clean unexpected stage: %s\n' "$actual" >&2
        return 1
    fi
    return "$status"
}
trap cleanup EXIT
mods=$stage/build/run/clientGameTest/mods
mkdir -p -- "$mods" "$stage/src" "$stage/gradle/wrapper"
cp -- "$root/gradlew" "$root/settings.gradle" "$root/gradle.properties" "$stage/"
cp -- "$root/gradle/wrapper/gradle-wrapper."{jar,properties} "$stage/gradle/wrapper/"
cp -R -- "$root/src/smoke" "$stage/src/"
cp -- "$qa/release-smoke.gradle" "$stage/build.gradle"
cp -- "$qa/headless-java.sh" "$qa/launch-clients.sh" "$stage/"
chmod u+x -- "$stage/gradlew" "$stage/headless-java.sh"
cp -- "$jar" "$mods/stashroute.jar"
cp -- "$baritone" "$mods/baritone.jar"
for i in "${!optional_ids[@]}"; do cp -- "${optional_jars[i]}" "$mods/${optional_ids[i]}.jar"; done
ids=$(IFS=,; printf '%s' "${optional_ids[*]}")
printf 'Release smoke inputs (SHA-256):\n'; sha256sum -- "$mods/"*.jar
cd -- "$stage"
if ! ./gradlew --no-daemon --console=plain "${gradle_args[@]}" "-Pminecraft_version=$mc" "-Ploader_version=$loader" \
        "-Pfabric_api_version=$api" "-PsmokeOptional=$ids" runClientGameTest; then
    # Capture diagnostics in CI stdout before removing the fresh stage. Never copy the save or game profile.
    for log in build/run/clientGameTest/qa-compositor.log build/run/clientGameTest/logs/latest.log; do
        if [[ -f $log ]]; then printf '\nLast 100 lines of %s:\n' "$log" >&2; tail -n 100 -- "$log" >&2; fi
    done
    exit 1
fi
