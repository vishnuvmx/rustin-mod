package com.sihipz.rustin.mixin;

import com.sihipz.rustin.backend.VulkanGuard;
import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.nativebridge.RustinNative;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;

@Mixin(CloudRenderer.class)
public abstract class CloudRendererMixin {
	@Shadow
	private CloudRenderer.TextureData texture;

	@Unique
	private CloudRenderer.TextureData rustin$cachedTexture;

	@Unique
	private Arena rustin$cellsArena;

	@Unique
	private MemorySegment rustin$cellsSegment;

	@Inject(method = "buildMesh", at = @At("HEAD"), cancellable = true)
	private void rustin$buildCloudMeshNative(
		@Coerce Enum<?> relativeCameraPos,
		ByteBuffer buffer,
		int cellX,
		int cellZ,
		boolean extruded,
		int radius,
		CallbackInfo ci
	) {
		if (!VulkanGuard.isActive() || !RustinConfig.get().nativeCloudMeshingEnabled) {
			return;
		}
		if (this.texture == null || buffer == null || !buffer.isDirect()) {
			return;
		}

		if (this.rustin$cachedTexture != this.texture) {
			long[] cells = this.texture.cells();
			this.rustin$cellsArena = Arena.ofAuto();
			this.rustin$cellsSegment = this.rustin$cellsArena.allocate(ValueLayout.JAVA_LONG, cells.length);
			MemorySegment.copy(cells, 0, this.rustin$cellsSegment, ValueLayout.JAVA_LONG, 0, cells.length);
			this.rustin$cachedTexture = this.texture;
		}

		int startPos = buffer.position();
		int remaining = buffer.remaining();
		if (remaining <= 0) {
			ci.cancel();
			return;
		}

		MemorySegment outSlice = MemorySegment.ofBuffer(buffer).asSlice(startPos, remaining);
		int written = RustinNative.buildCloudMesh(
			this.rustin$cellsSegment,
			this.texture.width(),
			this.texture.height(),
			relativeCameraPos.ordinal(),
			cellX,
			cellZ,
			extruded,
			radius,
			outSlice
		);
		buffer.position(startPos + written);
		ci.cancel();
	}
}
