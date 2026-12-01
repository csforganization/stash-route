# StashRoute 0.5.4 — translated interface and pinyin search

Requires Minecraft 26.2, Fabric Loader 0.19.5+, Fabric API 0.161.0+26.2 and Baritone 1.19.0.

**Search**
- The warehouse panel, the classification item picker and the category picker now share one query rule: every space-separated term must match, and each term is tested against the item id and the display name.
- With Just Enough Characters 4.6.9 installed, terms also match pinyin, so `zuanshi` finds 钻石. Without it the search stays literal, and the optional dependency never blocks startup if it is missing or broken.

**Interface language**
- All panel, region editor, amount and batch classification text now comes from the language files instead of hardcoded Chinese.
- `zh_cn` and `en_us` are complete and kept in sync with each other, including the `%s` arguments, so an English client no longer shows mixed-language text.
- Region validation errors ("invalid name", "out of range coordinate") are translated as well.

**Batch classification**
- Right-clicking a container or workbench, or picking up a stack with the cursor, now only pauses the selection instead of throwing the draft away.
- The draft resumes as soon as the screen is closed and the cursor is empty, so a full inventory can be unloaded mid-selection without redoing it.

**Carried over from 0.5.3**
- Task status is shown in the HUD and as toasts while a scan, transfer or pack task runs.

**Requirements unchanged**
- Baritone is still a hard dependency (`fabric.mod.json`): start the client without it and Fabric refuses to load StashRoute.
- Optional integrations: Xaero's World Map 1.47.2, Xaero's Minimap 26.6.2, XaeroPlus 2.37.2, Quick Shulker 3.1.0.
