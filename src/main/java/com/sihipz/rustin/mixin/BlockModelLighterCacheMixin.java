package com.sihipz.rustin.mixin;

import com.sihipz.rustin.meshing.SectionCompileContext;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockModelLighter.Cache.class)
public abstract class BlockModelLighterCacheMixin {
	@Shadow
	private boolean enabled;

	@Inject(method = "getLightCoords", at = @At("HEAD"), cancellable = true)
	private void rustin$getLightCoordsFlat(
		BlockState state,
		BlockAndTintGetter level,
		BlockPos pos,
		CallbackInfoReturnable<Integer> cir
	) {
		if (!this.enabled) {
			return;
		}
		SectionCompileContext ctx = SectionCompileContext.current();
		if (!ctx.isLightCacheActive()) {
			return;
		}
		int idx = ctx.paddedIndex(pos.getX(), pos.getY(), pos.getZ());
		if (idx < 0) {
			return;
		}
		if (ctx.hasLight(idx)) {
			cir.setReturnValue(ctx.getLight(idx));
			return;
		}
		int value = LightCoordsUtil.getLightCoords(LightCoordsUtil.BrightnessGetter.DEFAULT, level, state, pos);
		ctx.putLight(idx, value);
		cir.setReturnValue(value);
	}

	@Inject(method = "getShadeBrightness", at = @At("HEAD"), cancellable = true)
	private void rustin$getShadeBrightnessFlat(
		BlockState state,
		BlockAndTintGetter level,
		BlockPos pos,
		CallbackInfoReturnable<Float> cir
	) {
		if (!this.enabled) {
			return;
		}
		SectionCompileContext ctx = SectionCompileContext.current();
		if (!ctx.isLightCacheActive()) {
			return;
		}
		int idx = ctx.paddedIndex(pos.getX(), pos.getY(), pos.getZ());
		if (idx < 0) {
			return;
		}
		if (ctx.hasShade(idx)) {
			cir.setReturnValue(ctx.getShade(idx));
			return;
		}
		float value = state.getShadeBrightness(level, pos);
		ctx.putShade(idx, value);
		cir.setReturnValue(value);
	}
}
