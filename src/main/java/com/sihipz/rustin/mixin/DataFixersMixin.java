package com.sihipz.rustin.mixin;

import com.mojang.datafixers.DSL;
import com.mojang.datafixers.DataFixerBuilder;
import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.startup.StartupProfiler;
import net.minecraft.util.Util;
import net.minecraft.util.datafix.DataFixers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

@Mixin(DataFixers.class)
public abstract class DataFixersMixin {
	@Shadow
	@Final
	private static DataFixerBuilder.Result DATA_FIXER;

	@Inject(method = "optimize", at = @At("HEAD"), cancellable = true)
	private static void rustin$asyncParallelDfuOptimize(
		Set<DSL.TypeReference> types,
		CallbackInfoReturnable<CompletableFuture<?>> cir
	) {
		RustinConfig.load();
		StartupProfiler.markDfuStart();

		if (types.isEmpty()) {
			StartupProfiler.markDfuBlockingWaitEnd();
			return;
		}

		RustinConfig cfg = RustinConfig.get();
		if (!cfg.enabled || !cfg.asyncDfuOptimizationEnabled) {
			return;
		}

		DATA_FIXER.optimize(types, Util.backgroundExecutor())
			.whenComplete((ignored, err) -> StartupProfiler.markDfuBackgroundDone());

		StartupProfiler.markDfuBlockingWaitEnd();
		cir.setReturnValue(CompletableFuture.completedFuture(null));
	}
}
