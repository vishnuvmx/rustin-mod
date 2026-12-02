package com.sihipz.rustin.mixin;

import com.sihipz.rustin.metrics.RustinMetrics;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Shadow
	public abstract long getFrameTimeNs();

	@Inject(method = "runTick", at = @At("TAIL"))
	private void rustin$recordFrameTime(boolean renderLevel, CallbackInfo ci) {
		if (renderLevel) {
			RustinMetrics.recordFrameTimeNs(this.getFrameTimeNs());
		}
	}
}
