package com.sihipz.rustin.mixin;

import com.mojang.blaze3d.vertex.VertexSorting;
import com.sihipz.rustin.meshing.SectionCompileContext;
import com.sihipz.rustin.metrics.RustinMetrics;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SectionCompiler.class)
public abstract class SectionCompilerMixin {
	@Unique
	private static final ThreadLocal<Long> RUSTIN_COMPILE_START_NS = ThreadLocal.withInitial(() -> 0L);

	@Inject(method = "compile", at = @At("HEAD"))
	private void rustin$onCompileStart(
		SectionPos sectionPos,
		RenderSectionRegion region,
		VertexSorting vertexSorting,
		SectionBufferBuilderPack bufferPack,
		CallbackInfoReturnable<SectionCompiler.Results> cir
	) {
		RUSTIN_COMPILE_START_NS.set(System.nanoTime());
		SectionCompileContext.current().begin(sectionPos, region);
	}

	@Inject(method = "compile", at = @At("RETURN"))
	private void rustin$onCompileEnd(
		SectionPos sectionPos,
		RenderSectionRegion region,
		VertexSorting vertexSorting,
		SectionBufferBuilderPack bufferPack,
		CallbackInfoReturnable<SectionCompiler.Results> cir
	) {
		SectionCompileContext.current().end();
		long start = RUSTIN_COMPILE_START_NS.get();
		if (start != 0L) {
			RustinMetrics.recordSectionCompileNs(System.nanoTime() - start);
		}
	}
}
