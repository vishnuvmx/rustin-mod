package com.sihipz.rustin.mixin;

import com.sihipz.rustin.backend.VulkanGuard;
import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.culling.OctreeExtension;
import com.sihipz.rustin.nativebridge.RustinNative;
import com.sihipz.rustin.nativebridge.RustinScratch;
import net.minecraft.client.renderer.Octree;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;

@Mixin(SectionOcclusionGraph.class)
public abstract class SectionOcclusionGraphMixin {
	@Shadow
	public abstract Octree getOctree();

	@Shadow
	private static Frustum offsetFrustum(Frustum frustum) {
		throw new AssertionError();
	}

	@Unique
	private static final float CLOSE_SECTION_DISTANCE = 32.0f;

	@Inject(method = "addSectionsInFrustum", at = @At("HEAD"), cancellable = true)
	private void rustin$cullSectionsNative(
		Frustum frustum,
		List<SectionRenderDispatcher.RenderSection> visibleOut,
		List<SectionRenderDispatcher.RenderSection> nearbyOut,
		CallbackInfo ci
	) {
		if (!VulkanGuard.isActive() || !RustinConfig.get().nativeFrustumCullingEnabled) {
			return;
		}

		Octree octree = this.getOctree();
		if (!(octree instanceof OctreeExtension ext)) {
			return;
		}

		int count = ext.rustin$getSectionCount();
		if (count == 0) {
			ci.cancel();
			return;
		}

		Frustum offset = offsetFrustum(frustum);
		Matrix4f m = ((FrustumAccessor) offset).rustin$getMatrix();

		RustinScratch scratch = RustinScratch.current();
		scratch.ensureCullCapacity(count);

		MemorySegment planes = scratch.frustumPlanes();
		rustin$writeFrustumPlanes(m, planes);

		MemorySegment originsSeg = scratch.sectionOrigins();
		MemorySegment.copy(ext.rustin$getOriginsArray(), 0, originsSeg, ValueLayout.JAVA_INT, 0, count * 3);

		MemorySegment sortedPackedSeg = scratch.cullSortedPacked();
		BlockPos center = ext.rustin$getCameraSectionCenter();

		int visibleCount = RustinNative.cullAndSortSectionsFrustum(
			planes,
			offset.getCamX(),
			offset.getCamY(),
			offset.getCamZ(),
			center.getX(),
			center.getY(),
			center.getZ(),
			CLOSE_SECTION_DISTANCE,
			originsSeg,
			count,
			sortedPackedSeg
		);

		if (visibleCount > 0) {
			SectionRenderDispatcher.RenderSection[] sections = ext.rustin$getSectionsArray();
			for (int i = 0; i < visibleCount; i++) {
				int packed = sortedPackedSeg.getAtIndex(ValueLayout.JAVA_INT, i);
				SectionRenderDispatcher.RenderSection sec = sections[packed & 0x7FFF_FFFF];
				visibleOut.add(sec);
				if (packed < 0) {
					nearbyOut.add(sec);
				}
			}
		}

		ci.cancel();
	}

	@Unique
	private static void rustin$writeFrustumPlanes(Matrix4f m, MemorySegment dst) {

		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 0, m.m03() + m.m00());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 1, m.m13() + m.m10());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 2, m.m23() + m.m20());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 3, m.m33() + m.m30());

		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 4, m.m03() - m.m00());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 5, m.m13() - m.m10());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 6, m.m23() - m.m20());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 7, m.m33() - m.m30());

		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 8, m.m03() + m.m01());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 9, m.m13() + m.m11());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 10, m.m23() + m.m21());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 11, m.m33() + m.m31());

		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 12, m.m03() - m.m01());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 13, m.m13() - m.m11());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 14, m.m23() - m.m21());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 15, m.m33() - m.m31());

		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 16, m.m03() + m.m02());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 17, m.m13() + m.m12());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 18, m.m23() + m.m22());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 19, m.m33() + m.m32());

		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 20, m.m03() - m.m02());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 21, m.m13() - m.m12());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 22, m.m23() - m.m22());
		dst.setAtIndex(ValueLayout.JAVA_FLOAT, 23, m.m33() - m.m32());
	}
}
