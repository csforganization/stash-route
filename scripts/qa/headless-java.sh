#!/usr/bin/env bash
# JavaExec adapter. Never fall back to a host display or host network.
set -euo pipefail
ulimit -c 0
base=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
case $base in /tmp/stashroute-qa-*) ;; *) printf 'Not an isolated QA stage: %s\n' "$base" >&2; exit 2;; esac
case $PWD in "$base"/build/run/clientGameTest) ;; *) printf 'Unexpected game directory: %s\n' "$PWD" >&2; exit 2;; esac
if [[ ${1-} != __stashroute_inside ]]; then
    command -v bwrap >/dev/null || { printf 'This runner needs bubblewrap and unprivileged user namespaces.\n' >&2; exit 2; }
    realjava=${QA_REAL_JAVA:?}
    jdk=$(cd -- "$(dirname -- "$realjava")/.." && pwd -P)
    gradle_cache=${QA_GRADLE_CACHE:?}
    [[ -d $gradle_cache && -x $realjava ]]
    realjava="$jdk/bin/java"
    mkdir -m 700 -p -- "$base/sandbox/"{home,runtime,cache,config,data,tmp}
    # Hide host home trees, user-session sockets and host X sockets. Only the
    # pinned dependency cache and selected JDK are re-exposed read-only.
    # Keep this shell as bwrap's parent. With exec, --die-with-parent can fire
    # when Gradle retires the launching thread after 60 s during a loopback run.
    bwrap --unshare-user --unshare-net --unshare-pid --unshare-ipc --die-with-parent \
        --ro-bind / / --tmpfs /home --tmpfs /root --tmpfs /tmp --tmpfs /run/user \
        --dev /dev --dev-bind-try /dev/dri /dev/dri \
        --dev-bind-try /dev/nvidia0 /dev/nvidia0 --dev-bind-try /dev/nvidia1 /dev/nvidia1 \
        --dev-bind-try /dev/nvidiactl /dev/nvidiactl --dev-bind-try /dev/nvidia-modeset /dev/nvidia-modeset \
        --dev-bind-try /dev/nvidia-uvm /dev/nvidia-uvm --dev-bind-try /dev/nvidia-uvm-tools /dev/nvidia-uvm-tools \
        --proc /proc --ro-bind "$jdk" "$jdk" --ro-bind "$gradle_cache" "$gradle_cache" \
        --bind "$base" "$base" --chdir "$PWD" --clearenv \
        --setenv PATH /usr/bin:/bin --setenv LC_ALL C.UTF-8 \
        --setenv HOME "$base/sandbox/home" --setenv XDG_RUNTIME_DIR "$base/sandbox/runtime" \
        --setenv XDG_CACHE_HOME "$base/sandbox/cache" --setenv XDG_CONFIG_HOME "$base/sandbox/config" \
        --setenv XDG_DATA_HOME "$base/sandbox/data" --setenv TMPDIR "$base/sandbox/tmp" \
        --setenv QA_REAL_JAVA "$realjava" --setenv QA_SUBJECT "${QA_SUBJECT-}" \
        --setenv QA_LOOPBACK "${QA_LOOPBACK:?}" \
        -- /usr/bin/bash "$0" __stashroute_inside "$@"
    exit "$?"
fi
shift
rm -f -- .qa-java-status logs/latest.log
launcher=()
if command -v xvfb-run >/dev/null && command -v Xvfb >/dev/null && command -v xauth >/dev/null; then
    launcher=(xvfb-run -a -s '-screen 0 960x540x24 -nolisten tcp')
elif command -v gamescope >/dev/null; then
    launcher=(gamescope --backend headless -w 960 -h 540 -W 960 -H 540 --)
else
    printf 'No private display: install Xvfb/xvfb-run/xauth or gamescope/Xwayland.\n' >&2
    exit 2
fi
# A known gamescope/NVIDIA shutdown crash can occur after the Java child exits.
# Require the child's actual exit and the test marker (checked by Gradle).
deadline=180s
if [[ -f $base/integration/guest-only-quick || -f $base/integration/scenario && $(<"$base/integration/scenario") == preparation-absent ]]; then deadline=360s; fi
if [[ -d $base/src/smoke ]]; then deadline=360s; fi # Cold CI software renderer, including world creation.
if [[ -f $base/held-restart.enabled ]]; then deadline=300s; fi
set +e
timeout --kill-after=5s "$deadline" "${launcher[@]}" /usr/bin/bash -c '
    /usr/bin/bash "$@"
    code=$?
    printf "%s\n" "$code" > .qa-java-status
    exit "$code"
' qa-java "$base/launch-clients.sh" "$@" > qa-compositor.log 2>&1
launcher_status=$?
if [[ ! -f .qa-java-status ]]; then
    printf 'QA client did not exit normally (display launcher status %s); see %s/qa-compositor.log\n' "$launcher_status" "$PWD" >&2
    exit 1
fi
read -r client_status < .qa-java-status
printf 'QA client exited %s (display launcher exited %s)\n' "$client_status" "$launcher_status"
exit "$client_status"
