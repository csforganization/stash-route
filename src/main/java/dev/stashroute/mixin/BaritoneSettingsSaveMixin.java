package dev.stashroute.mixin;

import baritone.api.Settings;
import baritone.api.utils.SettingsUtil;
import dev.stashroute.navigation.WalkingSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Never persist StashRoute's temporary overrides, even when an independent setting is edited. */
@Mixin(value = SettingsUtil.class, remap = false)
abstract class BaritoneSettingsSaveMixin {
    @Inject(method = "save(Lbaritone/api/Settings;)V", at = @At("HEAD"),
            require = 1, expect = 1, allow = 1, cancellable = true, remap = false)
    private static void stashroute$deferTemporarySettings(Settings settings, CallbackInfo ci) {
        if (WalkingSettings.deferSave(settings)) ci.cancel();
    }
}
