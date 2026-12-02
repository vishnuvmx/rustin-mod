package com.sihipz.rustin.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.sihipz.rustin.backend.VulkanGuard;
import com.sihipz.rustin.config.RustinConfig;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.ShadowFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ShadowFeatureRenderer.class)
public abstract class ShadowFeatureRendererMixin {
	@Inject(method = "buildGroup", at = @At("HEAD"), cancellable = true)
	private void rustin$skipEmptyShadowGroup(
		FeatureFrameContext context,
		List<ShadowFeatureRenderer.Submit> submits,
		CallbackInfo ci
	) {
		if (!VulkanGuard.isActive() || !RustinConfig.get().shadowOptimizationEnabled) {
			return;
		}
		if (submits == null || submits.isEmpty()) {
			ci.cancel();
		}
	}

	@Inject(method = "prepare", at = @At("HEAD"), cancellable = true)
	private void rustin$skipDegenerateShadowSubmit(
		ShadowFeatureRenderer.Submit submit,
		VertexConsumer consumer,
		CallbackInfo ci
	) {
		if (!VulkanGuard.isActive() || !RustinConfig.get().shadowOptimizationEnabled) {
			return;
		}
		if (submit.radius() <= 0.001f || submit.pieces().isEmpty()) {
			ci.cancel();
		}
	}
}
