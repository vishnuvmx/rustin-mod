package com.sihipz.rustin.mixin;

import com.sihipz.rustin.meshing.SectionCompileContext;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ModelBlockRenderer.class)
public abstract class ModelBlockRendererMixin {
	@Shadow
	@Final
	private boolean cull;

	@Inject(method = "tesselateBlock", at = @At("HEAD"), cancellable = true)
	private void rustin$skipBuriedBlock(
		BlockQuadOutput output,
		float x,
		float y,
		float z,
		BlockAndTintGetter level,
		BlockPos pos,
		BlockState state,
		BlockStateModel model,
		long seed,
		CallbackInfo ci
	) {
		if (!this.cull) {
			return;
		}
		if (SectionCompileContext.current().isCompletelyBuried(state, pos)) {
			ci.cancel();
		}
	}

	@Inject(method = "shouldRenderFace", at = @At("HEAD"), cancellable = true)
	private void rustin$fastFaceCull(
		BlockAndTintGetter level,
		BlockState state,
		Direction direction,
		BlockPos neighborPos,
		CallbackInfoReturnable<Boolean> cir
	) {
		if (!this.cull) {
			return;
		}
		if (SectionCompileContext.current().isTriviallyOccluded(state, direction, neighborPos)) {
			cir.setReturnValue(false);
		}
	}
}
