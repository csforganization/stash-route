# Isolated Minecraft client gates (Linux)

## Release JAR gate — all matrix targets

Read the exact Minecraft, Fabric Loader, Fabric API, Baritone and Mod Menu versions from [the release matrix](../../gradle/compatibility.json). Build `+mc26.1.jar` against 26.1 for **26.1, 26.1.1 and 26.1.2** and `+mc26.4.jar` against 26.4 for **26.4 and 26.4.1**. Keep each SHA-256 unchanged across its exact `--mc` targets. Do not substitute a binary recompiled against a patch release. The 26.2 and 26.3 targets still have their own JARs. For each target, run the older endpoint without optional mods, the older endpoint with Mod Menu, and the recent endpoint with Mod Menu and JECharacters. For example:

```sh
jar=build/libs/stashroute-fabric-0.6.15+mc26.2.jar
baritone=/path/to/baritone-api-fabric-1.19.0.jar
probe=(bash scripts/qa/release-smoke.sh --mc 26.2 --jar "$jar" --baritone-jar "$baritone")
"${probe[@]}" --loader 0.19.3 --fabric-api 0.160.0+26.2
"${probe[@]}" --loader 0.19.3 --fabric-api 0.160.0+26.2 --optional-mod modmenu=/path/to/modmenu-20.0.0.jar
"${probe[@]}" --loader 0.20.1 --fabric-api 0.161.1+26.2 --optional-mod modmenu=/path/to/modmenu-20.0.4.jar \
  --optional-mod jecharacters=/path/to/jecharacters-26.1.2-fabric-4.6.9.jar
```

The release runner needs Python 3, Java 25 and the private-display/namespace tools below. Gradle may download missing dependencies/assets; use `--offline` with a warm cache. The **game** always runs offline, without access to your launcher profile. Fabric must discover the staged JARs from `mods/`, not production source outputs. The probe joins a real disposable singleplayer world, checks that Baritone's primary player/world match the client's, and opens the StashRoute warehouse from inventory. Without optional mods it classifies a barrel, withdraws and redeposits one iron ingot, and checks both inventories on the server. With Mod Menu it opens and closes the config via the registered factory. Every run checks literal search plus the presence or absence of real pinyin matches, as appropriate. Success requires the profile's expected markers including `STASHROUTE_RELEASE_SMOKE_PASS` in the client log, and a zero client exit. Hashes of the binaries and the marker are printed; the release runner removes its own stage (including the save) after printing failure diagnostics or passing. This smoke gate does not replace the detailed 26.2 regression suite below.

For a community Baritone port the runner also verifies the supplied binary against the matrix SHA-256. In the no-optionals scenario the player starts outside interaction range, presses F8 during pathing, then retries the withdrawal. The server must see a stop out of reach with unchanged inventories, followed by a successful approach and transfer (`STASHROUTE_RELEASE_WALK_PASS cancelled=true reached=true`).

## Automatic crafting and report gate

Run `python3 scripts/qa/report-gate.py --game GAME --jar SUBJECT --baritone-jar BARITONE`. It uses the matching Quick Shulker on the integrated server and client; one scenario omits JEI and one installs the pinned JEI build **with any required external MezzConfig**. On 26.2 the tested JEI JAR already includes its required library. The recipe-book state, enabled server rules, returned target, surplus and report UI are checked in the game, not inferred from method signatures. See [recipe-source fixtures](jei-fixtures.json) for exact inputs.

With both JEI configurations, the same locked oak slab request first leaves 64 logs untouched under limited crafting, then returns five slabs when the rule is disabled. The fixture compares the entire standard shaped and shapeless server catalogue with one multi-target client lookup, including counts, components and every ingredient alternative. Without JEI it also verifies the bundled data independently and prepares cake and a honey block with fixed container returns. With JEI it checks the live public catalogue and, on 26.2, three lecterns. Matching a grid does not mean every grid was physically crafted.

The full report command rejects unavailable stacks. CI uses `--check-available` to exercise the supported scenarios and emit explicit warnings for missing dependencies. For both 26.4 and 26.4.1, test Quick Shulker 3.1.1-26.4 alone and with JEI 32.5.0.18 plus MezzConfig 0.7.6. Every release run without Quick Shulker opens the preparation panel. Each run without any optional mods also makes and returns five oak slabs without granting the recipe, verifies the mining statistics for both temporary blocks, and checks the site for residue. The compilation target uses a separate compile-only JEI pin.

## Detailed 26.2 regression suite

Use an existing Java 25 toolchain and a **prewarmed Gradle/Loom cache** (Gradle wrapper, Minecraft 26.2, Fabric Loader 0.19.5, Fabric API 0.161.0+26.2, client assets). Requires `bwrap`, unprivileged user/network namespaces, and either Xvfb + `xvfb-run` + `xauth` with a working GL renderer, or gamescope + Xwayland. The runner never falls back to your desktop or the host network. It does not install packages or agree to any server EULA.

```sh
# Real vanilla-menu baseline (no StashRoute)
bash scripts/qa/run-smoke.sh

# Two actual Minecraft processes over private loopback TCP; only the guest loads StashRoute
jar=build/libs/stashroute-fabric-0.6.15+mc26.2.jar
baritone=/path/to/baritone-api-fabric-1.19.0.jar
bash scripts/qa/run-smoke.sh --loopback --jar "$jar" --baritone-jar "$baritone"

# Optional TCP crafting case with a real 26.2 content mod. Only the guest has StashRoute.
quick=/path/to/quickshulker-3.1.0-26.2.jar
sports=/path/to/Rhythm-of-the-Racket.jar
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --unlocked-crafting "$quick" "$sports"
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --unlocked-crafting "$quick" "$sports" --guest-jei /path/to/jei-26.2-fabric-30.48.0.244.jar
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --unlocked-crafting "$quick" "$sports" --guest-only-quick --guest-jei /path/to/jei-26.2-fabric-30.48.0.244.jar

# Run integration scenarios independently with the exact 26.2 Fabric dependencies
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --markers
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --held-actions
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --batch-resume
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --large-barrel /path/to/fabric-carpet-26.2.jar /path/to/carpet-tis-addition-26.2.jar
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --pack /path/to/quickshulker-3.1.0-26.2.jar
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --jei /path/to/jei-26.2-fabric-30.48.0.244.jar
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --jecharacters /path/to/jecharacters-26.1.2-fabric-4.6.9.jar
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --category /path/to/farmers-delight.jar /path/to/ubes-delight.jar
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone "$baritone"
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" \
  --xaero /path/to/world-map-1.47.2.jar /path/to/minimap-26.6.2.jar /path/to/xaeroplus-2.37.2.jar

# Native file preparation in a real survival TCP session (requires StashRoute 0.6.1+)
qa_deps=/path/to/26.2-jars
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" \
  --preparation "$qa_deps/quickshulker-3.1.0-26.2.jar" \
  --preparation-ipn "$qa_deps/InventoryProfilesNext-fabric-26.2-2.3.8.jar" \
  "$qa_deps/libIPN-fabric-26.2-6.9.0.jar" "$qa_deps/fabric-language-kotlin-1.14.2+kotlin.2.4.21.jar"
# Omit --preparation-ipn and its three paths to run with no Inventory Profiles Next.
# Targeted survival TCP fallback with neither client loading Quick Shulker.
# The host has no StashRoute. Requires a JAR implementing physical placement/recovery.
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --preparation-absent
```

Every command stages a fresh `/tmp/stashroute-qa-*`; Gradle runs offline without compiling the live project. To inspect the stage first, add `--prepare-only` and then run its `./gradlew --offline --console=plain runClientGameTest` from the printed directory. Collect any needed logs/screenshots, verify the exact stage path and that related processes have exited, then remove this run's stage when it is no longer needed. Preserve a stage only to reproduce an unresolved issue and record that in the handoff. Do not use a production play profile or world.

### Running with a full host `/tmp`

`TMPDIR` alone does not redirect `run-smoke.sh`: it stages under `/tmp`, and the game wrapper checks that prefix. A retained stage contains its own test sources, subject JAR and prior evidence. Starting it again replaces its logs and handshake files. Reuse its Baritone JAR and the machine's prewarmed Gradle cache as inputs. Keep game output in a fresh private directory on a filesystem with available space **and inodes**. Leave retained instances intact.

The following Linux recipe uses a private mount of `/tmp` for one invocation. Run it from an external shell at the project root after building the new subject JAR. It requires working (including nested) Bubblewrap user namespaces. Set `QA_SCRATCH` to an existing directory on an ample, executable filesystem outside `/tmp`, the project, and the Gradle cache. `baritone` may point at a retained stage even though the new mount will hide the old `/tmp`.

```sh
set -eu
: "${QA_SCRATCH:?set to an existing scratch directory}" "${jar:?set to the freshly built subject JAR}" "${baritone:?set to the Baritone binary}"
df -Ph -- /tmp "$QA_SCRATCH"; df -Pi -- /tmp "$QA_SCRATCH"
umask 077
qa_tmp=$(mktemp -d -- "$(realpath -e -- "$QA_SCRATCH")/stashroute-private-tmp-XXXXXXXX")
printf 'Private QA /tmp (includes logs): %s\n' "$qa_tmp"
cp -- "$baritone" "$qa_tmp/baritone.jar"
cp -- "$jar" "$qa_tmp/subject.jar"
bwrap --die-with-parent --bind / / --bind "$qa_tmp" /tmp --setenv TMPDIR /tmp \
    -- bash scripts/qa/run-smoke.sh --jar /tmp/subject.jar --baritone-jar /tmp/baritone.jar --held-actions
```

When the DSH command provider itself fails before Bash starts with `ENOSPC`, assigning `TMPDIR` inside a submitted command cannot change that provider's temp location. The private mount above applies to a shell which can already start. It does not change the host mount or the game wrapper's own network/display isolation.

## What the probe proves

- Same fixed seed (`2620262`) every time, with a small flat floor and a double chest set to 18 + 24 iron. Fabric's test input opens the real container screen and waits for 54 server-synchronized slots. A vanilla quick-move then changes the chest and player inventories; the test checks both on the server.
- With `--jar`, the test opens the actual classification UI from **both halves**, saves classifications, opens the warehouse from the inventory, and asserts that its quantity dialog reports **42**, not 84. Opening the chest again confirms the selection UI did not mutate stock.
- With `--loopback`, a Fabric test-only client hosts a disposable integrated world **without StashRoute**. A separate guest JVM joins `127.0.0.1:25569` through Minecraft's normal TCP multiplayer path, using an offline test identity and no LAN advertisement. The host independently verifies transfers and a clean disconnect. It is not a standalone dedicated server.
- Loopback with `--jar` also checks stale stock (`59` stays cached until a normal reopen reports `41`), a real Start withdrawal of `41` from two containers, F8 after `24/41`, Shift drag across two occupied slots without toggling them on revisit, and a deposit of `12` with only `5` free. The host checks that the remainder stays in the original slot, the filler and gold are unchanged, and the cursor is empty.
- The same guest visits an Overworld barrel and a Nether barrel at identical coordinates. The Nether initially shows no stock; scanning gives `9`, and returning to the Overworld shows the retained `11` without reopening. The guest then Starts beyond interaction range and walks on a short flat aisle. The host verifies movement, `11/11` withdrawn, the Nether's `9` untouched, and that the tested aisle's floor and air blocks did not change.
- Loopback also queues two consecutive compatible deposits for the same barrel. The host verifies iron `12`, gold `3`, and one increment of vanilla `OPEN_BARREL`.
- `--jei` checks the ingredient overlay's actual mouse hit region, including a compact six-row chest with a long custom title, and clicks the warehouse and classification buttons. It searches, hovers over, and selects a real item; the native tooltip text appears only while hovering. `--category` checks actual vanilla tabs and the supplied Ube's Delight tab, persisted selection, accepted and rejected deposits, and a withdrawal of an excluded item. For this content scenario only, both processes load the supplied content mods; the host still does not load StashRoute.
- `--held-actions` uses a fresh guest without preset bindings. In StashRoute's eight-row keybinding editor it checks that Deposit, Withdraw and Find all display as unbound, then assigns F13, F14 and F15 respectively. It clears Find with Backspace, checks the unbound state, and rebinds it to F16. A second click starts capture again: Escape must cancel capture without leaving the editor or changing the key. Done returns to the same config page; Cancel closes it. The test then checks that `options.txt` still records F16, and uses F16 in both walks below. A second matching iron stack distinguishes a main-hand deposit from other inventory slots. The host checks a withdrawal of 10 into a hand holding 60 (4 to the hand, 6 elsewhere). The guest classifies a closer barrel with 23 iron outside the selected region and verifies those 23 disappear from the warehouse total inside that region. On the first F16 walk, the test presses F8 during confirmed Baritone movement, checks the path stops and observes player position, both open counters and slot clicks. On the second walk the guest must reach the in-region double chest and leave its synchronized six-row menu open for 65 ticks. The server checks one chest opening, zero additional barrel openings, the player's position and unchanged stock. The guest checks zero slot clicks. Look for `STASHROUTE_QA_HELD_CLIENT_PASS` and `STASHROUTE_QA_HELD_SERVER_PASS` in addition to the loopback markers. The fixture opens the actual StashRoute config page directly; it does not test entry from Mod Menu's mod list.
- The same held-actions run temporarily replaces the isolated guest's `options.txt` with a directory, verifies the key editor reports the failed write, restores the original file and saves the final binding. After the successful Find, the host empties the double chest while its cached stock remains visible. The next Find must open and close the stale chest, send zero slot clicks, and leave both player inventory and the excluded barrel untouched.
- `--held-actions-restart` runs the same gameplay test, then starts a fresh guest JVM after both original processes exit successfully. Only the first guest's `options.txt` is copied into the new game directory. Without rebinding or joining a server, the new client must display Deposit F13, Withdraw F14 and Find F16 in the StashRoute editor. Require `STASHROUTE_QA_HELD_RESTART_PASS` in `restarted/logs/latest.log` in addition to the first run's markers and a successful Gradle exit. To select this check, use `bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --held-actions-restart` instead of `--held-actions`.
- `--jecharacters` checks that a 26.2 Fabric guest can use the actual JECharacters 4.6.9 matcher for full pinyin, initials, literal names, and mixed ID/name terms, without JEI. It exercises StashRoute’s shared matcher, not text entry in each of the three screens.
- `--large-barrel` loads Fabric Carpet on the guest, and Carpet + Carpet TIS Addition on the host. The guest classifies two existing 54-slot pairs, then reconnects after the host changes their stock. A QA-only mixin removes just `largeBarrel=true` from the second login's real Carpet rules packet. Opening one pair manually must refresh the original classification without reclassifying; scan-all must then refresh both pairs, with no server stock changes. The guest then removes a recovered pair through the batch UI. A simulated repeat while holding F10 must leave 7 ingots visible. Releasing and pressing F10 must restore the original 20 without a rescan. The host finally sends `largeBarrel=false`; the guest verifies the old pair snapshots are no longer visible and single barrels can be classified again.
- `--markers` types search queries in the actual warehouse screen, verifies a hidden selection stays queued, and withdraws from a loaded loose barrel while excluding a double chest with just one half in a warehouse region. It also inspects screenshots of the aimed card and world marker, including F1, an occluding wall, and unclassification. The host verifies that the excluded double chest stock is unchanged.
- `--batch-resume` checks that closing real chest, crafting, and inventory screens restores the point-selection draft, and that apply and F10 still work. It also picks four corners through actual sneak-right-clicks, confirms both halves of a double chest count once, verifies the third click clears the old selection, and applies the replacement area. The guest saves `batch-area-selection` with the HUD and world outline.
- `--preparation` uses Quick Shulker on both processes and optional IPN on the guest; **neither process loads Litematica or MaLiLib**. The fixture writes compressed `.litematic` files only into the isolated guest instance’s `schematics/`. The guest drives **Inventory → Prepare → Load projection file**, confirms replacements, searches the real catalog, edits quantities/options, and verifies they survive closing and reopening. It also rejects a malformed file without overwriting the draft, observes the saved HUD after the task, and captures the in-world HUD during an actual task and the last report screen.
- The host checks mixed packing, two separate single-item boxes, **27 + 1** single-item split, one-box cutoff, exact **30 of 64** withdrawal, untouched raw stock with crafting off, and **3 of 6** oak fences crafted via planks and sticks with crafting on. It verifies a failed return leaves the confirmed filled box with the player and an empty cursor. The warehouse search must select the actual unrelated shulker box when queried for its second stored item. The scenario also checks a loaded-warehouse scan and counts ordinary withdraw/deposit clicks with a QA-only packet probe, with or without IPN. The whole-stack probe moves three stacks and then 18/35 stacks in each direction, verifies one chest open per batch, compares actual QUICK_MOVE/PICKUP packets and records first-to-last dispatch time. It also verifies the IPN lock fallback, exact half-stack pickup, and eight oak-plank recipe repetitions in one result-slot QUICK_MOVE with exact return and excess.
- `--preparation-absent` uses two 26.2 clients. Only the survival guest has StashRoute. Neither side loads Quick Shulker, IPN, Litematica or MaLiLib. After the connection and classification baseline, the passive HUD must show 6 → 3 → 3 → 0 missing items during manual inventory changes, then disappear on clearing the draft. No task runs during that check.
- The host observes block states, real menus and mining statistics in seven survival cases. Each case must restore the fixture, leave no dropped items and match the expected inventory, stock, hands and cursor. A pickaxe may wear only during stonecutter recovery.
  1. Pack 30 of 42 iron, with the first real drop moved just outside pickup range.
  2. Reject the first sneak placement on the only available chest top after client prediction. The full box must return to its slot without a dig or automatic retry.
  3. Start unpacking again on that chest, recover the drop on the rear chest and deposit 30 iron. The supporting chest must retain all five emeralds.
  4. Cut two stone bricks into stairs and recover the cutter with a pickaxe in the main inventory.
  5. With a cutter but no pickaxe, fetch a table and use six bricks to make four stairs. Keep both stations.
  6. Using only barrel supports, craft three fences and return two planks and two sticks separately. The host checks sneak for table and box placement, normal use on opening, and the stack of three tables.
  7. With no space left, keep the filled box intact. Leave the existing workbench, cutter and shulker with five emeralds unchanged.
- The fallback fixture allows 1,800 ticks for physical preparation and 120 seconds for individual handshakes. The launcher allows 360 seconds total for `--preparation-absent` and `--guest-only-quick`. These checks exercise vanilla survival interactions and a deliberate denial through a host callback. They do not simulate arbitrary protection plugins.
- `--baritone` runs a stepped route, checks server stock, block integrity and the exact number of vanilla opens, then tests F8, settings persistence, and takeover by a separate Baritone task.
- At the end of a loopback run with Baritone 1.19.0, the isolated guest disconnects normally, returns to the title screen, stops that version's executor and verifies that its workers terminate. Without this test teardown, Baritone-only controls have reproduced JVM exit 248 because its cache workers remain alive after main. The teardown is compiled only into the QA fixture and cannot verify shutdown in an ordinary client. A nonzero guest JVM exit still fails the Gradle task.
- With caller-supplied `--xaero` binaries, the two-process TCP fixture loads the three exact versions only in the guest. The guest uses the actual World Map buttons to pick two corners, saves and deletes the region, and checks the overlay registration. The host separately checks that the map operations did not change stock. This check does not measure minimap pixels. It does not download or extract dependencies from a launcher profile.
- `--pack` also fills all 54 chest slots, then requests 10 iron from a portable shulker. A read-only visit must leave all 10 in the box with zero slot clicks. The host then frees five spaces without updating the guest cache. The next request must recheck, store five and leave five in the box with an empty cursor and no loose iron.
- `--unlocked-crafting` uses Quick Shulker and Rhythm of the Racket on both ends. The guest requests a cue, a billiards table, a book and five oak slabs in one draft, with all four recipes absent from the recipe book. The host checks the packed box, the two surplus units and the untouched personal slots. The optional `--guest-jei` flag loads JEI on the guest only. Add `--guest-only-quick` to omit Quick Shulker from the host. The host must record table and box mining in that case and zero mining when both ends support portable menus.
- The 26.2 bare release gate shift-clicks the only ingot before first classification. It checks the warehouse board for stale inventory, then returns the ingot and runs the minecart and automatic transfer scenarios. The 26.2 JEI gate chooses between two identically named regions by bounds and blacklists the first empty box (red). The server must find three lecterns in the returned blue box and the red box in its original slot.

## Evidence and boundaries

The stage's `build/run/clientGameTest/logs/latest.log` contains `STASHROUTE_QA_VANILLA_SMOKE_PASS`. In loopback mode look instead in `build/run/clientGameTest/{host,guest}/logs/latest.log` for `STASHROUTE_QA_LOOPBACK_SERVER_PASS` and `STASHROUTE_QA_LOOPBACK_CLIENT_PASS`. The guest (or single client) also emits `STASHROUTE_QA_MOD_DEDUP_PASS` when a jar was provided. File preparation additionally requires `STASHROUTE_QA_PREPARATION_{SERVER,CLIENT}_PASS` and `STASHROUTE_QA_IPN_TRANSFER_{SERVER,CLIENT}_PASS` plus `STASHROUTE_QA_WHOLE_{SERVER,CLIENT}_PASS`, `STASHROUTE_QA_LARGE_{SERVER,CLIENT}_PASS` (18 and 35 slots), and `STASHROUTE_QA_CRAFT_BATCH_{SERVER,CLIENT}_PASS`; the no-QS fallback requires `STASHROUTE_QA_PREPARATION_ABSENT_{SERVER,CLIENT}_PASS` and all ten `STASHROUTE_QA_PHYSICAL_{PACK,UNPACK,STONECUTTER,TABLE,BLOCKED}_{SERVER,CLIENT}_PASS` markers. The preparation guest saves the options, active HUD, saved HUD, and last-report PNGs under `guest/screenshots/`. A pass requires the expected markers, successful JVM exits, and a successful Gradle task. On some gamescope/NVIDIA setups the compositor returns 139 **after** both JVMs exit; its exit is not treated as a pass by itself. Display diagnostics are in `build/run/clientGameTest/qa-compositor.log`.

The runner no longer enables the 0.6.0 preparation guest’s [startup atlas workaround](https://gitlab.com/distant-horizons-team/distant-horizons/-/work_items/1292). The obsolete shim was removed after no-projection boot checks. The ordinary-transfer packet probe only observes outgoing clicks and does not change them.

The clients get private home, config, working directories, display sockets and network namespaces, with only loopback available. Minecraft can report `Network is unreachable` for built-in Mojang service checks; no outbound connection succeeds. The test does not use the player's launcher, profile, saves, options or credentials. This is a smoke test, not full acceptance: see the [26.2 multiplayer checklist](../../docs/acceptance-26.2.md) for stock changes, dimensions, Shift drag, capacity, cancellation, navigation, and optional integrations. A standalone unmodified dedicated server needs its operator to review and accept its EULA separately; this runner deliberately does not start one.
