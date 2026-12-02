package com.sihipz.rustin.mixin;

import com.sihipz.rustin.startup.StartupProfiler;
import net.minecraft.server.Bootstrap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Bootstrap.class)
public abstract class BootstrapMixin {
	@Inject(method = "bootStrap", at = @At("HEAD"))
	private static void rustin$onBootstrapStart(CallbackInfo ci) {
		StartupProfiler.markBootstrapStart();
	}

	@Inject(method = "bootStrap", at = @At("RETURN"))
	private static void rustin$onBootstrapEnd(CallbackInfo ci) {
		StartupProfiler.markBootstrapEnd();
	}
}
