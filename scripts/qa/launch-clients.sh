#!/usr/bin/env bash
# Run by the private display server; all game state is under the QA stage.
set -euo pipefail
base=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
run="$base/build/run/clientGameTest"
[[ $PWD == "$run" && -n ${QA_REAL_JAVA-} && -n ${QA_LOOPBACK-} ]]
scenario=
if [[ -f $base/integration/scenario ]]; then
    read -r scenario < "$base/integration/scenario"
fi

run_game() {
    local dir=$1 role=$2 username=$3 subject=$4
    shift 4
    local -a args=("$@") extra=()
    local i found=false
    for ((i = 0; i + 1 < ${#args[@]}; i++)); do
        if [[ ${args[i]} == --username ]]; then
            args[i+1]=$username
            found=true
        fi
    done
    $found || { printf 'Loom did not pass the expected --username argument.\n' >&2; return 2; }
    cd -- "$dir"
    export QA_LOOPBACK_ROLE="$role" QA_EXPECT_STASHROUTE=false
    local added="$subject" dep
    if [[ -n $subject ]]; then
        QA_EXPECT_STASHROUTE=true
    fi
    if [[ -n $subject && -f $base/integration/baritone.jar ]]; then
        added+="${added:+:}$base/integration/baritone.jar"
    fi
    if [[ $scenario == large-barrel ]]; then
        added+="${added:+:}$base/integration/dependency-0.jar"
        # TIS is installed only where the rule changes block behavior.
        [[ $role != host ]] || added+=":$base/integration/dependency-1.jar"
    elif [[ $role == guest || $scenario == category || $scenario == cookery || $scenario == pack ]]; then
        for dep in "$base/integration/"dependency-*.jar; do
            [[ -f $dep ]] || continue
            added+="${added:+:}$dep"
        done
    elif [[ $scenario == preparation && -f $base/integration/dependency-0.jar ]]; then
        # Only Quick Shulker needs to answer the guest's menu opens on the host.
        added+="${added:+:}$base/integration/dependency-0.jar"
    elif [[ $scenario == unlocked-crafting ]]; then
        if [[ ! -f $base/integration/guest-only-quick ]]; then
            added+="${added:+:}$base/integration/dependency-0.jar"
        fi
        added+="${added:+:}$base/integration/dependency-1.jar"
    fi
    if [[ $role == guest && $scenario == unlocked-crafting && -f $base/integration/guest-jei.jar ]]; then
        added+="${added:+:}$base/integration/guest-jei.jar"
    fi
    if [[ $role == guest && -f $base/integration/modmenu.jar ]]; then
        added+="${added:+:}$base/integration/modmenu.jar"
    fi
    if [[ -n $added ]]; then
        extra+=("-Dfabric.addMods=$added")
    fi
    if [[ $role == guest && $scenario == baritone ]]; then
        extra+=(-Dstashroute.traceNavigation=true)
    fi
    exec "$QA_REAL_JAVA" -Duser.home="$HOME" -Djava.io.tmpdir="$TMPDIR" \
        "${extra[@]}" "${args[@]}" --gameDir "$dir"
}

if [[ $QA_LOOPBACK != true ]]; then
    run_game "$run" integrated StashRouteQA "${QA_SUBJECT-}" "$@"
fi

export QA_LOOPBACK_DIR="$run/handshake"
mkdir -m 700 -p -- "$QA_LOOPBACK_DIR" "$run/host" "$run/guest"
rm -f -- "$QA_LOOPBACK_DIR/"* "$run/host/logs/latest.log" "$run/guest/logs/latest.log"
if [[ -n ${QA_SUBJECT-} ]]; then
    touch -- "$QA_LOOPBACK_DIR/subject"
fi
if [[ -n $scenario ]]; then
    touch -- "$QA_LOOPBACK_DIR/$scenario"
fi
if [[ -f $base/integration/guest-only-quick ]]; then
    touch -- "$QA_LOOPBACK_DIR/guest-only-quick"
fi
if [[ $scenario == unlocked-crafting && -f $base/integration/guest-jei.jar ]]; then
    touch -- "$QA_LOOPBACK_DIR/guest-jei"
fi
if [[ $scenario == preparation && -f $base/integration/dependency-1.jar ]]; then
    touch -- "$QA_LOOPBACK_DIR/preparation-ipn"
fi
if [[ -f $base/integration/modmenu.jar ]]; then
    touch -- "$QA_LOOPBACK_DIR/preparation-modmenu"
fi
(run_game "$run/host" host StashRouteHost '' "$@") > "$run/host/jvm.log" 2>&1 &
host_pid=$!
trap 'kill "$host_pid" 2>/dev/null || true' EXIT
for ((attempt = 0; attempt < 600; attempt++)); do
    [[ -f $QA_LOOPBACK_DIR/ready ]] && break
    if ! kill -0 "$host_pid" 2>/dev/null; then
        printf 'Loopback host stopped before becoming ready; see host/jvm.log\n' >&2
        exit 1
    fi
    sleep 0.1
done
[[ -f $QA_LOOPBACK_DIR/ready ]] || { printf 'Loopback host did not start within 60s; see host/jvm.log\n' >&2; exit 1; }
(run_game "$run/guest" guest StashRouteQA "${QA_SUBJECT-}" "$@") > "$run/guest/jvm.log" 2>&1
wait "$host_pid"
trap - EXIT

if [[ $scenario == held-actions && -f $base/held-restart.enabled ]]; then
    # Fresh process and evidence; carry forward only the options saved by this guest.
    restarted="$run/restarted"
    mkdir -m 700 -- "$restarted" # Refuse to overwrite earlier restart evidence.
    cp -- "$run/guest/options.txt" "$restarted/options.txt"
    (run_game "$restarted" restart StashRouteQA "${QA_SUBJECT:?}" "$@") > "$restarted/jvm.log" 2>&1
fi
