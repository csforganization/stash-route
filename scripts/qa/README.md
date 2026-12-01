# Isolated Minecraft 26.2 smoke tests (Linux)

Use an existing Java 25 toolchain and a **prewarmed Gradle/Loom cache** (Gradle wrapper, Minecraft 26.2, Fabric Loader 0.19.5, Fabric API 0.161.0+26.2, client assets). Requires `bwrap`, unprivileged user/network namespaces, and either Xvfb + `xvfb-run` + `xauth` with a working GL renderer, or gamescope + Xwayland. The runner never falls back to your desktop or the host network. It does not install packages or agree to any server EULA.

```sh
# Real vanilla-menu baseline (no StashRoute)
bash scripts/qa/run-smoke.sh

# Two actual Minecraft processes over private loopback TCP; only the guest loads StashRoute
jar=build/libs/stashroute-0.5.4.jar
baritone=/path/to/baritone-api-fabric-1.19.0.jar
bash scripts/qa/run-smoke.sh --loopback --jar "$jar" --baritone-jar "$baritone"

# Run integration scenarios independently with the exact 26.2 Fabric dependencies
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --markers
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --batch-resume
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --jei /path/to/jei-26.2-fabric-30.48.0.244.jar
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --jecharacters /path/to/jecharacters-26.1.2-fabric-4.6.9.jar
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" --category /path/to/farmers-delight.jar /path/to/ubes-delight.jar
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone "$baritone"
bash scripts/qa/run-smoke.sh --jar "$jar" --baritone-jar "$baritone" \
  --xaero /path/to/world-map-1.47.2.jar /path/to/minimap-26.6.2.jar /path/to/xaeroplus-2.37.2.jar
```

Every command stages a fresh `/tmp/stashroute-qa-*`; Gradle runs offline without compiling the live project. To inspect the stage first, add `--prepare-only` and then run its `./gradlew --offline --console=plain runClientGameTest` from the printed directory. Keep the printed stage for logs; removal is optional once you no longer need the evidence. Do not use a production play profile or world.

## What the probe proves

- Same fixed seed (`2620262`) every time, with a small flat floor and a double chest set to 18 + 24 iron. Fabric's test input opens the real container screen and waits for 54 server-synchronized slots. A vanilla quick-move then changes the chest and player inventories; the test checks both on the server.
- With `--jar`, the test opens the actual classification UI from **both halves**, saves classifications, opens the warehouse from the inventory, and asserts that its quantity dialog reports **42**, not 84. Opening the chest again confirms the selection UI did not mutate stock.
- With `--loopback`, a Fabric test-only client hosts a disposable integrated world **without StashRoute**. A separate guest JVM joins `127.0.0.1:25569` through Minecraft's normal TCP multiplayer path, using an offline test identity and no LAN advertisement. The host independently verifies transfers and a clean disconnect. It is not a standalone dedicated server.
- Loopback with `--jar` also checks stale stock (`59` stays cached until a normal reopen reports `41`), a real Start withdrawal of `41` from two containers, F8 after `24/41`, Shift drag across two occupied slots without toggling them on revisit, and a deposit of `12` with only `5` free. The host checks that the remainder stays in the original slot, the filler and gold are unchanged, and the cursor is empty.
- The same guest visits an Overworld barrel and a Nether barrel at identical coordinates. The Nether initially shows no stock; scanning gives `9`, and returning to the Overworld shows the retained `11` without reopening. The guest then Starts beyond interaction range and walks on a short flat aisle. The host verifies movement, `11/11` withdrawn, the Nether's `9` untouched, and that the tested aisle's floor and air blocks did not change.
- Loopback also queues two consecutive compatible deposits for the same barrel. The host verifies iron `12`, gold `3`, and one increment of vanilla `OPEN_BARREL`.
- `--jei` checks the ingredient overlay's actual mouse hit region, including a compact six-row chest with a long custom title, and clicks the warehouse and classification buttons. It searches, hovers over, and selects a real item; the native tooltip text appears only while hovering. `--category` checks actual vanilla tabs and the supplied Ube's Delight tab, persisted selection, accepted and rejected deposits, and a withdrawal of an excluded item. For this content scenario only, both processes load the supplied content mods; the host still does not load StashRoute.
- `--jecharacters` checks that a 26.2 Fabric guest can use the actual JECharacters 4.6.9 matcher for full pinyin, initials, literal names, and mixed ID/name terms, without JEI. It exercises StashRoute’s shared matcher, not text entry in each of the three screens.
- `--markers` types search queries in the actual warehouse screen, verifies a hidden selection stays queued, and withdraws from a loaded loose barrel while excluding a double chest with just one half in a warehouse region. It also inspects screenshots of the aimed card and world marker, including F1, an occluding wall, and unclassification. The host verifies that the excluded double chest stock is unchanged.
- `--batch-resume` uses actual chest, crafting, and inventory screens to verify that closing them restores the batch selection. It then applies that same draft and checks the changed classification, and confirms that F10 still cancels a draft.
- `--baritone` runs a stepped route, checks server stock, block integrity and the exact number of vanilla opens, then tests F8, settings persistence, and takeover by a separate Baritone task. In this environment, gameplay markers can all be present before the guest exits with JVM status 248 (a cached-world worker remains alive after main). The same shutdown failure was reproduced with only the official Baritone and no StashRoute. The runner deliberately reports that exit as a failure; read both game logs and `guest/jvm.log` to distinguish it from a failed gameplay assertion.
- With caller-supplied `--xaero` binaries, the two-process TCP fixture loads the three exact versions only in the guest. The guest uses the actual World Map buttons to pick two corners, saves and deletes the region, and checks the overlay registration. The host separately checks that the map operations did not change stock. This check does not measure minimap pixels. It does not download or extract dependencies from a launcher profile.

## Evidence and boundaries

The stage's `build/run/clientGameTest/logs/latest.log` contains `STASHROUTE_QA_VANILLA_SMOKE_PASS`. In loopback mode look instead in `build/run/clientGameTest/{host,guest}/logs/latest.log` for `STASHROUTE_QA_LOOPBACK_SERVER_PASS` and `STASHROUTE_QA_LOOPBACK_CLIENT_PASS`. The guest (or single client) also emits `STASHROUTE_QA_MOD_DEDUP_PASS` when a jar was provided. A pass requires the expected markers, successful JVM exits, and a successful Gradle task. On some gamescope/NVIDIA setups the compositor returns 139 **after** both JVMs exit; its exit is not treated as a pass by itself. Display diagnostics are in `build/run/clientGameTest/qa-compositor.log`.

The clients get private home, config, working directories, display sockets and network namespaces, with only loopback available. Minecraft can report `Network is unreachable` for built-in Mojang service checks; no outbound connection succeeds. The test does not use the player's launcher, profile, saves, options or credentials. This is a smoke test, not full acceptance: see the [26.2 multiplayer checklist](../../docs/acceptance-26.2.md) for stock changes, dimensions, Shift drag, capacity, cancellation, navigation, and optional integrations. A standalone unmodified dedicated server needs its operator to review and accept its EULA separately; this runner deliberately does not start one.
