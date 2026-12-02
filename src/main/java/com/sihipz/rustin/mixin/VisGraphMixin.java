package com.sihipz.rustin.mixin;

import com.sihipz.rustin.backend.VulkanGuard;
import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.nativebridge.RustinNative;
import com.sihipz.rustin.nativebridge.RustinScratch;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.BitSet;

@Mixin(VisGraph.class)
public abstract class VisGraphMixin {
	@Shadow
	private int empty;

	@Unique
	private final long[] rustin$opaqueWords = new long[RustinNative.VISGRAPH_OPAQUE_WORDS];

	@Inject(method = "setOpaque", at = @At("HEAD"))
	private void rustin$recordOpaque(BlockPos pos, CallbackInfo ci) {
		if (!VulkanGuard.isActive() || !RustinConfig.get().nativeVisGraphEnabled) {
			return;
		}
		int idx = (pos.getX() & 15) | ((pos.getZ() & 15) << 4) | ((pos.getY() & 15) << 8);
		this.rustin$opaqueWords[idx >> 6] |= (1L << (idx & 63));
	}

	@Inject(method = "resolve", at = @At("HEAD"), cancellable = true)
	private void rustin$resolveNative(CallbackInfoReturnable<VisibilitySet> cir) {
		if (!VulkanGuard.isActive() || !RustinConfig.get().nativeVisGraphEnabled) {
			return;
		}

		VisibilitySet result = new VisibilitySet();
		int opaqueCount = 4096 - this.empty;
		if (opaqueCount < 256) {
			result.setAll(true);
			cir.setReturnValue(result);
			return;
		}
		if (this.empty == 0) {
			result.setAll(false);
			cir.setReturnValue(result);
			return;
		}

		MemorySegment opaqueSeg = RustinScratch.current().visOpaqueBits();
		MemorySegment.copy(this.rustin$opaqueWords, 0, opaqueSeg, ValueLayout.JAVA_LONG, 0, RustinNative.VISGRAPH_OPAQUE_WORDS);
		long mask = RustinNative.solveVisGraph(opaqueSeg);

		BitSet data = ((VisibilitySetAccessor) result).rustin$getData();
		while (mask != 0L) {
			int bit = Long.numberOfTrailingZeros(mask);
			data.set(bit);
			mask &= mask - 1L;
		}

		cir.setReturnValue(result);
	}
}
