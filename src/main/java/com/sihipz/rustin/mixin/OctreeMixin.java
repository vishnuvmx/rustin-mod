package com.sihipz.rustin.mixin;

import com.sihipz.rustin.culling.OctreeExtension;
import net.minecraft.client.renderer.Octree;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Arrays;

@Mixin(Octree.class)
public abstract class OctreeMixin implements OctreeExtension {
	@Shadow
	@Final
	private BlockPos cameraSectionCenter;

	@Unique
	private SectionRenderDispatcher.RenderSection[] rustin$sections = new SectionRenderDispatcher.RenderSection[256];

	@Unique
	private int[] rustin$origins = new int[256 * 3];

	@Unique
	private int rustin$count = 0;

	@Inject(method = "add", at = @At("RETURN"))
	private void rustin$trackAddedSection(
		SectionRenderDispatcher.RenderSection section,
		CallbackInfoReturnable<Boolean> cir
	) {
		if (!Boolean.TRUE.equals(cir.getReturnValue())) {
			return;
		}
		int idx = this.rustin$count;
		if (idx >= this.rustin$sections.length) {
			int newCap = this.rustin$sections.length << 1;
			this.rustin$sections = Arrays.copyOf(this.rustin$sections, newCap);
			this.rustin$origins = Arrays.copyOf(this.rustin$origins, newCap * 3);
		}
		this.rustin$sections[idx] = section;
		long node = section.getSectionNode();
		int base = idx * 3;
		this.rustin$origins[base] = SectionPos.sectionToBlockCoord(SectionPos.x(node));
		this.rustin$origins[base + 1] = SectionPos.sectionToBlockCoord(SectionPos.y(node));
		this.rustin$origins[base + 2] = SectionPos.sectionToBlockCoord(SectionPos.z(node));
		this.rustin$count = idx + 1;
	}

	@Override
	public int rustin$getSectionCount() {
		return this.rustin$count;
	}

	@Override
	public SectionRenderDispatcher.RenderSection[] rustin$getSectionsArray() {
		return this.rustin$sections;
	}

	@Override
	public int[] rustin$getOriginsArray() {
		return this.rustin$origins;
	}

	@Override
	public BlockPos rustin$getCameraSectionCenter() {
		return this.cameraSectionCenter;
	}
}
