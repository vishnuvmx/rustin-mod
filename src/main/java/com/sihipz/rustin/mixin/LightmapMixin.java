package com.sihipz.rustin.mixin;

import com.sihipz.rustin.backend.VulkanGuard;
import com.sihipz.rustin.config.RustinConfig;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Lightmap.class)
public abstract class LightmapMixin {
	@Unique
	private boolean rustin$hasCachedState = false;
	@Unique
	private int rustin$blockFactorBits;
	@Unique
	private int rustin$skyFactorBits;
	@Unique
	private int rustin$brightnessBits;
	@Unique
	private int rustin$darknessBits;
	@Unique
	private int rustin$nightVisionBits;
	@Unique
	private int rustin$bossDarkeningBits;
	@Unique
	private int rustin$blockTintX, rustin$blockTintY, rustin$blockTintZ;
	@Unique
	private int rustin$skyColorX, rustin$skyColorY, rustin$skyColorZ;
	@Unique
	private int rustin$ambientX, rustin$ambientY, rustin$ambientZ;
	@Unique
	private int rustin$nightColorX, rustin$nightColorY, rustin$nightColorZ;

	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void rustin$skipUnchangedLightmapRender(LightmapRenderState state, CallbackInfo ci) {
		if (!state.needsUpdate) {
			return;
		}
		if (!VulkanGuard.isActive() || !RustinConfig.get().lightmapCachingEnabled) {
			this.rustin$hasCachedState = false;
			return;
		}

		int bf = Float.floatToRawIntBits(state.blockFactor);
		int sf = Float.floatToRawIntBits(state.skyFactor);
		int br = Float.floatToRawIntBits(state.brightness);
		int dk = Float.floatToRawIntBits(state.darknessEffectScale);
		int nv = Float.floatToRawIntBits(state.nightVisionEffectIntensity);
		int bd = Float.floatToRawIntBits(state.bossOverlayWorldDarkening);

		Vector3fc bt = state.blockLightTint;
		Vector3fc sc = state.skyLightColor;
		Vector3fc ac = state.ambientColor;
		Vector3fc nc = state.nightVisionColor;
		if (bt == null || sc == null || ac == null || nc == null) {
			this.rustin$hasCachedState = false;
			return;
		}

		int btx = Float.floatToRawIntBits(bt.x());
		int bty = Float.floatToRawIntBits(bt.y());
		int btz = Float.floatToRawIntBits(bt.z());
		int scx = Float.floatToRawIntBits(sc.x());
		int scy = Float.floatToRawIntBits(sc.y());
		int scz = Float.floatToRawIntBits(sc.z());
		int acx = Float.floatToRawIntBits(ac.x());
		int acy = Float.floatToRawIntBits(ac.y());
		int acz = Float.floatToRawIntBits(ac.z());
		int ncx = Float.floatToRawIntBits(nc.x());
		int ncy = Float.floatToRawIntBits(nc.y());
		int ncz = Float.floatToRawIntBits(nc.z());

		if (this.rustin$hasCachedState
			&& bf == this.rustin$blockFactorBits
			&& sf == this.rustin$skyFactorBits
			&& br == this.rustin$brightnessBits
			&& dk == this.rustin$darknessBits
			&& nv == this.rustin$nightVisionBits
			&& bd == this.rustin$bossDarkeningBits
			&& btx == this.rustin$blockTintX && bty == this.rustin$blockTintY && btz == this.rustin$blockTintZ
			&& scx == this.rustin$skyColorX && scy == this.rustin$skyColorY && scz == this.rustin$skyColorZ
			&& acx == this.rustin$ambientX && acy == this.rustin$ambientY && acz == this.rustin$ambientZ
			&& ncx == this.rustin$nightColorX && ncy == this.rustin$nightColorY && ncz == this.rustin$nightColorZ
		) {
			ci.cancel();
			return;
		}

		this.rustin$hasCachedState = true;
		this.rustin$blockFactorBits = bf;
		this.rustin$skyFactorBits = sf;
		this.rustin$brightnessBits = br;
		this.rustin$darknessBits = dk;
		this.rustin$nightVisionBits = nv;
		this.rustin$bossDarkeningBits = bd;
		this.rustin$blockTintX = btx;
		this.rustin$blockTintY = bty;
		this.rustin$blockTintZ = btz;
		this.rustin$skyColorX = scx;
		this.rustin$skyColorY = scy;
		this.rustin$skyColorZ = scz;
		this.rustin$ambientX = acx;
		this.rustin$ambientY = acy;
		this.rustin$ambientZ = acz;
		this.rustin$nightColorX = ncx;
		this.rustin$nightColorY = ncy;
		this.rustin$nightColorZ = ncz;
	}
}
