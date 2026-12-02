package com.sihipz.rustin.mixin;

import com.sihipz.rustin.Rustin;
import com.sihipz.rustin.config.RustinConfig;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Crypt;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.security.KeyPair;
import java.util.concurrent.CompletableFuture;

@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
	@Shadow
	private KeyPair keyPair;

	@Unique
	private CompletableFuture<KeyPair> rustin$asyncKeyPair;

	@Unique
	private long rustin$loadLevelStartNs;

	@Inject(method = "initializeKeyPair", at = @At("HEAD"), cancellable = true)
	private void rustin$asyncKeyPairInit(CallbackInfo ci) {
		if (!((Object) this instanceof IntegratedServer)) {
			return;
		}
		RustinConfig cfg = RustinConfig.get();
		if (!cfg.enabled || !cfg.asyncKeypairEnabled) {
			return;
		}
		this.rustin$asyncKeyPair = CompletableFuture.supplyAsync(() -> {
			try {
				return Crypt.generateKeyPair();
			} catch (Exception e) {
				throw new IllegalStateException("Failed to generate server key pair", e);
			}
		}, Util.backgroundExecutor());
		ci.cancel();
	}

	@Inject(method = "getKeyPair", at = @At("HEAD"))
	private void rustin$ensureKeyPairReady(CallbackInfoReturnable<KeyPair> cir) {
		if (this.keyPair == null && this.rustin$asyncKeyPair != null) {
			this.keyPair = this.rustin$asyncKeyPair.join();
			this.rustin$asyncKeyPair = null;
		}
	}

	@Inject(method = "loadLevel", at = @At("HEAD"))
	private void rustin$onLoadLevelStart(CallbackInfo ci) {
		this.rustin$loadLevelStartNs = System.nanoTime();
	}

	@Inject(method = "loadLevel", at = @At("RETURN"))
	private void rustin$onLoadLevelEnd(CallbackInfo ci) {
		if (this.rustin$loadLevelStartNs != 0L) {
			long ms = (System.nanoTime() - this.rustin$loadLevelStartNs) / 1_000_000L;
			Rustin.LOGGER.info(
				"[Rustin WorldLoad] Server loadLevel finished in {} ms (asyncKeypair={}, fastWorldLoad={}, spawnRadius={})",
				ms,
				RustinConfig.get().asyncKeypairEnabled,
				RustinConfig.get().fastWorldLoadEnabled,
				RustinConfig.get().playerSpawnChunkRadius
			);
		}
	}
}
