#!/usr/bin/env bash
# A separate Loom project, built from the repository's pins, never the live source tree.
set -euo pipefail
qa_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
root=$(cd -- "$qa_dir/../.." && pwd -P)
jar=
prepare_only=false
verify_restart=false
loopback=false
scenario=
baritone=
mods=()
preparation_ipn=()
unlocked_guest_jei=
guest_only_quick=false
modmenu=
preparation_modmenu=
add_mods() {
    local dep prior
    for dep; do
        dep=$(realpath -e -- "$dep")
        if [[ ! -f $dep || $dep != *.jar || $dep == *-sources.jar ]]; then
            printf 'Expected an installed binary jar: %s\n' "$dep" >&2
            exit 2
        fi
        for prior in "${mods[@]}"; do
            if [[ $dep == "$prior" ]]; then
                printf 'Provide distinct jars: %s\n' "$dep" >&2
                exit 2
            fi
        done
        mods+=("$dep")
    done
}
set_scenario() {
    if [[ -n $scenario ]]; then
        printf 'Choose one optional integration scenario per run.\n' >&2
        exit 2
    fi
    scenario=$1
    shift
    add_mods "$@"
}
while (($#)); do
    case $1 in
        --jar) jar=$(realpath -e -- "${2:?expected the finished StashRoute jar}"); shift 2 ;;
        --prepare-only) prepare_only=true; shift ;;
        --loopback) loopback=true; shift ;;
        --xaero)
            set_scenario xaero "${2:?expected World Map jar}" "${3:?expected Minimap jar}" "${4:?expected XaeroPlus jar}"
            shift 4 ;;
        --baritone) baritone=${2:?expected a Fabric Baritone jar}; set_scenario baritone; shift 2 ;;
        --baritone-jar) baritone=${2:?expected a Fabric Baritone jar}; shift 2 ;;
        --jei) set_scenario jei "${2:?expected Fabric JEI jar}"; shift 2 ;;
        --jecharacters) set_scenario jecharacters "${2:?expected Fabric JECharacters jar}"; shift 2 ;;
        --markers) set_scenario markers; shift ;;
        --held-actions) set_scenario held-actions; shift ;;
        --held-actions-restart) set_scenario held-actions; verify_restart=true; shift ;;
        --batch-resume) set_scenario batch-resume; shift ;;
        --large-barrel) set_scenario large-barrel "${2:?expected Fabric Carpet jar}" "${3:?expected Carpet TIS Addition jar}"; shift 3 ;;
        --pack) set_scenario pack "${2:?expected Quick Shulker jar}"; shift 2 ;;
        --preparation)
            # The launcher loads dependency-0 (Quick Shulker) on the host as well as the guest.
            set_scenario preparation "${2:?expected Quick Shulker jar}"
            shift 2 ;;
        --preparation-ipn)
            if ((${#preparation_ipn[@]})); then
                printf 'Specify --preparation-ipn only once.\n' >&2; exit 2
            fi
            preparation_ipn=("${2:?expected Inventory Profiles Next jar}" "${3:?expected libIPN jar}" "${4:?expected Fabric Language Kotlin jar}")
            shift 4 ;;
        --preparation-absent) set_scenario preparation-absent; shift ;;
        --unlocked-crafting)
            set_scenario unlocked-crafting "${2:?expected Quick Shulker jar}" "${3:?expected Rhythm of the Racket jar}"
            shift 3 ;;
        --guest-only-quick)
            [[ $scenario == unlocked-crafting ]] || { printf '%s requires --unlocked-crafting.\n' --guest-only-quick >&2; exit 2; }
            guest_only_quick=true; shift ;;
        --guest-jei)
            [[ $scenario == unlocked-crafting ]] || { printf '%s requires --unlocked-crafting.\n' --guest-jei >&2; exit 2; }
            [[ -z $unlocked_guest_jei ]] || { printf 'Specify --guest-jei only once.\n' >&2; exit 2; }
            unlocked_guest_jei=$(realpath -e -- "${2:?expected Fabric JEI jar}")
            shift 2 ;;
        --preparation-modmenu) preparation_modmenu=${2:?expected Mod Menu jar}; shift 2 ;;
        --cookery) set_scenario cookery "${2:?expected Fabric Cookery jar}"; shift 2 ;;
        --category) set_scenario category "${2:?expected Farmers Delight jar}" "${3:?expected Ubes Delight jar}"; shift 3 ;;
        *) printf 'Usage: bash %s [--jar finished.jar --baritone-jar baritone.jar] [--loopback] [--xaero world-map.jar minimap.jar xaeroplus.jar | --baritone baritone.jar | --jei jei.jar | --jecharacters jecharacters.jar | --held-actions | --held-actions-restart | --markers | --batch-resume | --pack quickshulker.jar | --preparation quickshulker.jar [--preparation-ipn ipn.jar libipn.jar kotlin.jar] | --preparation-absent | --unlocked-crafting quickshulker.jar rhythm-of-the-racket.jar [--guest-jei jei.jar] [--guest-only-quick] | --cookery cookery.jar | --category farmers-delight.jar ubes-delight.jar] [--prepare-only]\n' "$0" >&2; exit 2 ;;
    esac
done
if ((${#preparation_ipn[@]})); then
    if [[ $scenario != preparation ]]; then
        printf '%s requires --preparation.\n' --preparation-ipn >&2; exit 2
    fi
    add_mods "${preparation_ipn[@]}"
fi
if [[ -n $preparation_modmenu ]]; then
    [[ $scenario == preparation ]] || { printf '%s requires --preparation.\n' --preparation-modmenu >&2; exit 2; }
    preparation_modmenu=$(realpath -e -- "$preparation_modmenu")
    [[ -f $preparation_modmenu && $preparation_modmenu == *.jar && $preparation_modmenu != *-sources.jar ]] || exit 2
fi
if [[ -n $jar && ( ! -f $jar || $jar != *.jar || $jar == *-sources.jar ) ]]; then
    printf 'Expected a finished mod jar, not a sources jar: %s\n' "$jar" >&2; exit 2
fi
if [[ -n $jar && -z $baritone ]]; then
    printf 'StashRoute requires --baritone-jar or --baritone with the official Fabric API JAR.\n' >&2; exit 2
fi
if [[ -n $baritone ]]; then
    baritone=$(realpath -e -- "$baritone")
    if [[ ! -f $baritone || $baritone != *.jar || $baritone == *-sources.jar ]]; then
        printf 'Expected a binary Baritone JAR: %s\n' "$baritone" >&2; exit 2
    fi
fi
if [[ -n $unlocked_guest_jei && ( ! -f $unlocked_guest_jei || $unlocked_guest_jei != *.jar || $unlocked_guest_jei == *-sources.jar ) ]]; then
    printf 'Expected a binary JEI jar: %s\n' "$unlocked_guest_jei" >&2
    exit 2
fi
if [[ -n $scenario ]]; then
    if [[ -z $jar ]]; then
        printf '%s requires --jar; it uses a separate TCP guest.\n' "$scenario" >&2; exit 2
    fi
    loopback=true
fi
umask 077
stage=$(mktemp -d /tmp/stashroute-qa-XXXXXXXX)
# Retain logs and evidence even on failure; a later invocation always makes a fresh stage.
printf 'StashRoute QA stage: %s\n' "$stage"
mkdir -p -- "$stage/gradle/wrapper" "$stage/src/gametest/java/dev/stashroute/qa/mixin" "$stage/src/gametest/resources"
cp -- "$root/gradlew" "$root/build.gradle" "$root/settings.gradle" "$root/gradle.properties" "$root/LICENSE" "$stage/"
cp -- "$root/gradle/wrapper/gradle-wrapper.jar" "$root/gradle/wrapper/gradle-wrapper.properties" "$stage/gradle/wrapper/"
# The production build reads version pins even when the stage has no production sources.
cp -- "$root/gradle/compatibility.json" "$stage/gradle/"
# Keep the historical complex probe on its tested environment, regardless of the new release floors.
printf '\nminecraft_version=26.2\nloader_version=0.19.5\nfabric_api_version=0.161.0+26.2\n' >> "$stage/gradle.properties"
cp -- "$qa_dir/isolated-client.gradle" "$qa_dir/headless-java.sh" "$qa_dir/launch-clients.sh" "$stage/"
cp -- "$qa_dir/"{VanillaSmoke,LoopbackSmoke,HeldActionsSmoke,TransferSmoke,TravelSmoke,XaeroSmoke,BaritoneSmoke,JeiSmoke,CategorySmoke,MarkerSmoke,CookerySmoke,PackSmoke,PreparationSmoke,PhysicalFallbackSmoke,UnlockedCraftingSmoke,PreparationFileFixture,IpnTransferSmoke,TransferClickProbe}.java \
    "$stage/src/gametest/java/dev/stashroute/qa/"
cp -- "$qa_dir/"{TransferClickMixin,LargeBarrelRecoveryMixin}.java "$stage/src/gametest/java/dev/stashroute/qa/mixin/"
cp -- "$qa_dir/fabric.mod.json" "$qa_dir/stashroute-qa.mixins.json" "$stage/src/gametest/resources/"
printf '\napply from: "isolated-client.gradle"\n' >> "$stage/build.gradle"
chmod u+x -- "$stage/gradlew" "$stage/headless-java.sh"
if [[ -n $jar ]]; then
    cp -- "$jar" "$stage/stashroute-under-test.jar"
fi
if $verify_restart; then
    touch -- "$stage/held-restart.enabled"
fi
if $loopback; then
    touch -- "$stage/loopback.enabled"
fi
if [[ -n $baritone ]]; then
    mkdir -p -- "$stage/integration"
    cp -- "$baritone" "$stage/integration/baritone.jar"
fi
if [[ -n $scenario ]]; then
    mkdir -p -- "$stage/integration"
    printf '%s\n' "$scenario" > "$stage/integration/scenario"
    for i in "${!mods[@]}"; do
        cp -- "${mods[i]}" "$stage/integration/dependency-$i.jar"
    done
fi
if $guest_only_quick; then touch -- "$stage/integration/guest-only-quick"; fi
if [[ -n $unlocked_guest_jei ]]; then
    cp -- "$unlocked_guest_jei" "$stage/integration/guest-jei.jar"
fi
if [[ -n $preparation_modmenu ]]; then
    cp -- "$preparation_modmenu" "$stage/integration/modmenu.jar"
fi
if $prepare_only; then
    exit 0
fi
# Offline uses the Gradle/Fabric/asset cache, not a launcher profile. The game is
# launched separately by headless-java.sh in a private network/display namespace.
cd -- "$stage"
./gradlew --offline --console=plain runClientGameTest
