package com.sihipz.rustin.culling;

import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;

public interface OctreeExtension {
	int rustin$getSectionCount();

	SectionRenderDispatcher.RenderSection[] rustin$getSectionsArray();

	int[] rustin$getOriginsArray();

	BlockPos rustin$getCameraSectionCenter();
}
