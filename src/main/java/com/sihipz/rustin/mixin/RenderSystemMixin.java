package com.sihipz.rustin.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.sihipz.rustin.backend.VulkanGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSystem.class)
public abstract class RenderSystemMixin {
	@Inject(method = "initRenderer", at = @At("TAIL"))
	private static void rustin$onInitRenderer(GpuDevice device, CallbackInfo ci) {
		VulkanGuard.onRendererInitialized(device);
	}
}
