package com.sihipz.rustin.mixin;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import com.sihipz.rustin.backend.VulkanGuard;
import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.vulkan.VulkanCommandStats;
import it.unimi.dsi.fastutil.objects.ReferenceList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Objects;

@Mixin(VulkanRenderPass.class)
public abstract class VulkanRenderPassMixin {
	@Shadow
	protected VulkanRenderPipeline pipeline;

	@Shadow
	@Final
	protected ReferenceList<Object> uniforms;

	@Unique
	private static final int MAX_TRACKED_VB_SLOTS = 8;

	@Unique
	private final long[] rustin$boundVbHandles = new long[MAX_TRACKED_VB_SLOTS];

	@Unique
	private final long[] rustin$boundVbOffsets = new long[MAX_TRACKED_VB_SLOTS];

	@Unique
	private int rustin$boundVbMask = 0;

	@Unique
	private long rustin$boundIbHandle = 0L;

	@Unique
	private IndexType rustin$boundIbType = null;

	@Unique
	private boolean rustin$hasScissor = false;

	@Unique
	private int rustin$scissorX, rustin$scissorY, rustin$scissorW, rustin$scissorH;

	@Inject(method = "setPipeline", at = @At("HEAD"), cancellable = true)
	private void rustin$dedupPipeline(BackendRenderPipeline nextPipeline, CallbackInfo ci) {
		if (!VulkanGuard.isActive() || !RustinConfig.get().vulkanRenderPassDedupEnabled) {
			return;
		}
		if (nextPipeline != null && nextPipeline == this.pipeline) {
			VulkanCommandStats.recordSkippedPipeline();
			ci.cancel();
		}
	}

	@Inject(method = "setUniform", at = @At("HEAD"), cancellable = true)
	private void rustin$dedupUniform(int slot, Object value, CallbackInfo ci) {
		if (!VulkanGuard.isActive() || !RustinConfig.get().vulkanRenderPassDedupEnabled) {
			return;
		}
		if (slot >= 0 && slot < this.uniforms.size()) {
			Object existing = this.uniforms.get(slot);
			if (Objects.equals(existing, value)) {
				VulkanCommandStats.recordSkippedUniform();
				ci.cancel();
			}
		}
	}

	@Inject(method = "setVertexBuffer", at = @At("HEAD"), cancellable = true)
	private void rustin$dedupVertexBuffer(int slot, GpuBufferSlice slice, CallbackInfo ci) {
		if (slice == null || slot < 0 || slot >= MAX_TRACKED_VB_SLOTS) {
			return;
		}
		if (!VulkanGuard.isActive() || !RustinConfig.get().vulkanRenderPassDedupEnabled) {
			return;
		}
		if (!(slice.buffer() instanceof VulkanGpuBuffer vkBuf)) {
			return;
		}
		long handle = vkBuf.vkBuffer();
		long offset = slice.offset();
		int bit = 1 << slot;
		if ((this.rustin$boundVbMask & bit) != 0
			&& this.rustin$boundVbHandles[slot] == handle
			&& this.rustin$boundVbOffsets[slot] == offset
		) {
			VulkanCommandStats.recordSkippedVertexBuffer();
			ci.cancel();
			return;
		}
		this.rustin$boundVbMask |= bit;
		this.rustin$boundVbHandles[slot] = handle;
		this.rustin$boundVbOffsets[slot] = offset;
	}

	@Inject(method = "setIndexBuffer", at = @At("HEAD"), cancellable = true)
	private void rustin$dedupIndexBuffer(GpuBuffer buffer, IndexType indexType, CallbackInfo ci) {
		if (buffer == null || indexType == null) {
			return;
		}
		if (!VulkanGuard.isActive() || !RustinConfig.get().vulkanRenderPassDedupEnabled) {
			return;
		}
		if (!(buffer instanceof VulkanGpuBuffer vkBuf)) {
			return;
		}
		long handle = vkBuf.vkBuffer();
		if (this.rustin$boundIbType == indexType && this.rustin$boundIbHandle == handle) {
			VulkanCommandStats.recordSkippedIndexBuffer();
			ci.cancel();
			return;
		}
		this.rustin$boundIbHandle = handle;
		this.rustin$boundIbType = indexType;
	}

	@Inject(method = "enableScissor", at = @At("HEAD"), cancellable = true)
	private void rustin$dedupScissor(int x, int y, int width, int height, CallbackInfo ci) {
		if (!VulkanGuard.isActive() || !RustinConfig.get().vulkanRenderPassDedupEnabled) {
			return;
		}
		if (this.rustin$hasScissor
			&& this.rustin$scissorX == x
			&& this.rustin$scissorY == y
			&& this.rustin$scissorW == width
			&& this.rustin$scissorH == height
		) {
			VulkanCommandStats.recordSkippedScissor();
			ci.cancel();
			return;
		}
		this.rustin$hasScissor = true;
		this.rustin$scissorX = x;
		this.rustin$scissorY = y;
		this.rustin$scissorW = width;
		this.rustin$scissorH = height;
	}
}
