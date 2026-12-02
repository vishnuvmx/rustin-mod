package com.sihipz.rustin.command;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.sihipz.rustin.Rustin;
import com.sihipz.rustin.backend.VulkanGuard;
import com.sihipz.rustin.compat.ModCompat;
import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.metrics.RustinMetrics;
import com.sihipz.rustin.metrics.SectionCopyBenchmark;
import com.sihipz.rustin.nativebridge.RustinNative;
import com.sihipz.rustin.startup.StartupProfiler;
import com.sihipz.rustin.vulkan.VulkanCommandStats;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class RustinCommands {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private RustinCommands() {
	}

	public static void register() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			dispatcher.register(
				ClientCommands.literal("rustin")
					.then(ClientCommands.literal("status").executes(ctx -> showStatus(ctx.getSource())))
					.then(ClientCommands.literal("metrics")
						.then(ClientCommands.literal("reset").executes(ctx -> resetMetrics(ctx.getSource())))
						.then(ClientCommands.literal("export")
							.executes(ctx -> exportMetrics(ctx.getSource(), "baseline"))
							.then(ClientCommands.argument("label", StringArgumentType.word())
								.executes(ctx -> exportMetrics(
									ctx.getSource(),
									StringArgumentType.getString(ctx, "label")
								)))))
					.then(ClientCommands.literal("bench")
						.executes(ctx -> runBench(ctx.getSource(), 20))
						.then(ClientCommands.argument("iterations", IntegerArgumentType.integer(1, 200))
							.executes(ctx -> runBench(
								ctx.getSource(),
								IntegerArgumentType.getInteger(ctx, "iterations")
							))))
					.then(ClientCommands.literal("capture")
						.then(ClientCommands.argument("label", StringArgumentType.word())
							.executes(ctx -> captureParityScreenshot(
								ctx.getSource(),
								StringArgumentType.getString(ctx, "label")
							))))
					.then(ClientCommands.literal("config")
						.then(ClientCommands.literal("reload").executes(ctx -> reloadConfig(ctx.getSource()))))
					.then(ClientCommands.literal("startup").executes(ctx -> showStartupProfile(ctx.getSource())))
			);
		});
	}

	private static int showStatus(FabricClientCommandSource source) {
		DeviceInfo info = VulkanGuard.getDeviceInfo();
		RustinMetrics.Snapshot snap = RustinMetrics.snapshot();

		source.sendFeedback(Component.literal(String.format(
			Locale.ROOT,
			"[Rustin] State: %s | Native: %s (ABI v%d)",
			VulkanGuard.getState(),
			RustinNative.isLoaded() ? "LOADED" : "UNLOADED",
			RustinNative.getAbiVersion()
		)));

		if (info != null) {
			source.sendFeedback(Component.literal(String.format(
				Locale.ROOT,
				"[Rustin] Backend: %s | GPU: %s (%s, %s)",
				info.backendName(),
				info.name(),
				info.type(),
				info.driverInfo()
			)));
		}

		if (VulkanGuard.getDisableReason() != null) {
			source.sendFeedback(Component.literal("[Rustin] Reason: " + VulkanGuard.getDisableReason()));
		}

		source.sendFeedback(Component.literal(String.format(
			Locale.ROOT,
			"[Rustin] Frames (%d): avg %.2f ms (%.1f FPS) | 1%% low %.2f ms (%.1f FPS)",
			snap.frameSamples(),
			snap.avgFrameTimeMs(),
			snap.avgFps(),
			snap.onePercentLowFrameTimeMs(),
			snap.onePercentLowFps()
		)));

		if (ModCompat.isSodiumLoaded() && snap.totalSectionsCompiled() == 0) {
			source.sendFeedback(Component.literal("[Rustin] Chunk compile: handled by Sodium"));
		} else {
			source.sendFeedback(Component.literal(String.format(
				Locale.ROOT,
				"[Rustin] Chunk compile (%d/%d): avg %.1f us | p50 %.1f us | p95 %.1f us | p99 %.1f us",
				snap.sectionSamples(),
				snap.totalSectionsCompiled(),
				snap.avgSectionCompileUs(),
				snap.p50SectionCompileUs(),
				snap.p95SectionCompileUs(),
				snap.p99SectionCompileUs()
			)));
		}

		VulkanCommandStats.Snapshot vkStats = VulkanCommandStats.snapshot();
		source.sendFeedback(Component.literal(String.format(
			Locale.ROOT,
			"[Rustin] Vulkan skipped binds: total=%d (pipe=%d, uni=%d, vb=%d, ib=%d, scissor=%d)",
			vkStats.totalSkipped(),
			vkStats.skippedPipelines(),
			vkStats.skippedUniforms(),
			vkStats.skippedVertexBuffers(),
			vkStats.skippedIndexBuffers(),
			vkStats.skippedScissors()
		)));

		if (!ModCompat.getShortTags().isEmpty()) {
			source.sendFeedback(Component.literal("[Rustin] Compat: " + String.join(", ", ModCompat.getShortTags())));
		}

		return 1;
	}

	private static int reloadConfig(FabricClientCommandSource source) {
		RustinConfig.load();
		ModCompat.detectAndApply(RustinConfig.get());
		source.sendFeedback(Component.literal("[Rustin] Reloaded config/rustin.json and re-applied mod compatibility overrides."));
		return 1;
	}

	private static int showStartupProfile(FabricClientCommandSource source) {
		StartupProfiler.Snapshot s = StartupProfiler.snapshot();
		source.sendFeedback(Component.literal(String.format(
			Locale.ROOT,
			"[Rustin Startup] Total=%d ms | JVM->Mixin=%d ms | Bootstrap=%d ms | DFU wait=%d ms (bg=%d ms) | "
				+ "ClientInit=%d ms | VulkanInit=%d ms | ResourceReload=%d ms",
			s.totalToTitleScreenMs(),
			s.jvmToMixinPluginMs(),
			s.bootstrapDurationMs(),
			s.dfuBlockingWaitMs(),
			s.dfuBackgroundDurationMs(),
			s.clientInitMs(),
			s.vulkanInitMs(),
			s.resourceReloadDurationMs()
		)));
		source.sendFeedback(Component.literal(String.format(
			Locale.ROOT,
			"[Rustin PackCache] diskLoaded=%s | hits=%d | misses=%d | zipScansAvoided=%d",
			s.packDiskCacheLoaded(),
			s.packCacheHits(),
			s.packCacheMisses(),
			s.zipScansAvoided()
		)));
		return 1;
	}

	private static int resetMetrics(FabricClientCommandSource source) {
		RustinMetrics.reset();
		VulkanCommandStats.reset();
		source.sendFeedback(Component.literal("[Rustin] Rolling frame, chunk-compile, and Vulkan stats reset."));
		return 1;
	}

	private static int exportMetrics(FabricClientCommandSource source, String label) {
		Minecraft mc = Minecraft.getInstance();
		Path outDir = mc.gameDirectory.toPath().resolve("rustin-benchmarks");
		try {
			Path file = RustinMetrics.exportJson(outDir, label);
			source.sendFeedback(Component.literal("[Rustin] Exported benchmark JSON: " + file.toAbsolutePath()));
			Rustin.LOGGER.info("Exported Rustin benchmark metrics to {}", file.toAbsolutePath());
			return 1;
		} catch (IOException e) {
			source.sendError(Component.literal("[Rustin] Failed to export metrics: " + e.getMessage()));
			return 0;
		}
	}

	private static int runBench(FabricClientCommandSource source, int iterations) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) {
			source.sendError(Component.literal("[Rustin] Load a world before running /rustin bench."));
			return 0;
		}

		SectionCopyBenchmark.Result res = SectionCopyBenchmark.run(mc.level, mc.player.blockPosition(), iterations);
		if (res.sectionsSampled() == 0) {
			source.sendError(Component.literal("[Rustin] No non-empty chunk sections loaded near player."));
			return 0;
		}

		double speedup = res.avgRustVisUs() > 0.0 ? res.avgVanillaVisUs() / res.avgRustVisUs() : 0.0;
		String summary = String.format(
			Locale.ROOT,
			"[Rustin Bench] %d sections x %d iters | Java->OffHeap extract: %.2f us | FFM 16KiB copy: %.2f us | "
				+ "VisGraph vanilla: %.2f us vs Rust: %.2f us (%.2fx) | Parity: %d/%d exact",
			res.sectionsSampled(),
			res.iterations(),
			res.avgExtractUs(),
			res.avgFfmCopyUs(),
			res.avgVanillaVisUs(),
			res.avgRustVisUs(),
			speedup,
			res.parityChecks() - res.parityMismatches(),
			res.parityChecks()
		);
		source.sendFeedback(Component.literal(summary));
		Rustin.LOGGER.info("{}", summary);
		return 1;
	}

	private static int captureParityScreenshot(FabricClientCommandSource source, String label) {
		Minecraft mc = Minecraft.getInstance();
		String safeLabel = label.replaceAll("[^a-zA-Z0-9._-]", "_");
		Path parityDir = mc.gameDirectory.toPath().resolve("rustin-parity");
		try {
			Files.createDirectories(parityDir);
		} catch (IOException e) {
			source.sendError(Component.literal("[Rustin] Failed to create parity dir: " + e.getMessage()));
			return 0;
		}

		String fileName = safeLabel + ".png";
		Screenshot.grab(
			parityDir.toFile(),
			fileName,
			mc.gameRenderer.mainRenderTarget(),
			1,
			msg -> source.sendFeedback(Component.literal("[Rustin Parity] ").append(msg))
		);

		writeParityMetadata(parityDir.resolve(safeLabel + ".meta.json"), mc, safeLabel);
		return 1;
	}

	private static void writeParityMetadata(Path metaPath, Minecraft mc, String label) {
		Map<String, Object> meta = new LinkedHashMap<>();
		meta.put("timestampUtc", Instant.now().toString());
		meta.put("label", label);
		meta.put("rustinState", VulkanGuard.getState().name());
		DeviceInfo info = VulkanGuard.getDeviceInfo();
		if (info != null) {
			meta.put("backend", info.backendName());
			meta.put("gpuName", info.name());
			meta.put("gpuType", info.type().name());
			meta.put("gpuDriver", info.driverInfo());
		}
		if (mc.player != null) {
			meta.put("posX", mc.player.getX());
			meta.put("posY", mc.player.getY());
			meta.put("posZ", mc.player.getZ());
			meta.put("yaw", mc.player.getYRot());
			meta.put("pitch", mc.player.getXRot());
		}
		if (mc.level != null) {
			meta.put("dimension", mc.level.dimension().identifier().toString());
			meta.put("gameTime", mc.level.getGameTime());
		}
		try (Writer w = Files.newBufferedWriter(metaPath)) {
			GSON.toJson(meta, w);
		} catch (IOException e) {
			Rustin.LOGGER.warn("Failed to write parity metadata {}", metaPath, e);
		}
	}
}
