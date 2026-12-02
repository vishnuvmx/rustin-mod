package com.sihipz.rustin.mixin;

import com.sihipz.rustin.startup.PathPackDirectoryCache;
import com.sihipz.rustin.startup.PersistentPackIndexCache;
import com.sihipz.rustin.startup.StartupProfiler;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraft.util.Unit;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Mixin(ReloadableResourceManager.class)
public abstract class ReloadableResourceManagerMixin {
	@Shadow
	@Final
	private PackType type;

	@Inject(method = "createReload", at = @At("HEAD"))
	private void rustin$onReloadStart(
		Executor backgroundExecutor,
		Executor gameExecutor,
		CompletableFuture<Unit> waitingFor,
		List<PackResources> packs,
		CallbackInfoReturnable<ReloadInstance> cir
	) {
		if (this.type == PackType.CLIENT_RESOURCES) {
			PathPackDirectoryCache.invalidateAll();
			StartupProfiler.markInitialResourceReloadStart();
		}
	}

	@Inject(method = "createReload", at = @At("RETURN"))
	private void rustin$onReloadCreated(
		Executor backgroundExecutor,
		Executor gameExecutor,
		CompletableFuture<Unit> waitingFor,
		List<PackResources> packs,
		CallbackInfoReturnable<ReloadInstance> cir
	) {
		if (this.type == PackType.CLIENT_RESOURCES) {
			ReloadInstance instance = cir.getReturnValue();
			if (instance != null) {
				instance.done().whenComplete((ignored, err) -> {
					PersistentPackIndexCache.saveIfDirtyAsync();
					StartupProfiler.markInitialResourceReloadDone();
				});
			}
		}
	}
}
