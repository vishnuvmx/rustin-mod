package com.sihipz.rustin.mixin;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.sihipz.rustin.backend.VulkanGuard;
import com.sihipz.rustin.config.RustinConfig;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(PostChain.class)
public abstract class PostChainMixin {
	@Shadow
	@Final
	private List<PostPass> passes;

	@Inject(method = "addToFrame", at = @At("HEAD"), cancellable = true)
	private void rustin$skipEmptyPostChain(
		FrameGraphBuilder builder,
		int width,
		int height,
		PostChain.TargetBundle targets,
		CallbackInfo ci
	) {
		if (!VulkanGuard.isActive() || !RustinConfig.get().postProcessOptimizationEnabled) {
			return;
		}
		if (this.passes == null || this.passes.isEmpty()) {
			ci.cancel();
		}
	}
}
