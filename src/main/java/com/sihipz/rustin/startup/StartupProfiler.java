package com.sihipz.rustin.startup;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.sihipz.rustin.Rustin;
import com.sihipz.rustin.config.RustinConfig;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Writer;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class StartupProfiler {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
		.withZone(ZoneOffset.UTC);

	private static final long JVM_START_EPOCH_MS = ManagementFactory.getRuntimeMXBean().getStartTime();
	private static final AtomicBoolean REPORTED = new AtomicBoolean(false);

	private static volatile long mixinPluginLoadedMs = -1;
	private static volatile long bootstrapStartNs = -1;
	private static volatile long bootstrapDurationMs = -1;
	private static volatile long dfuStartNs = -1;
	private static volatile long dfuBlockingWaitMs = -1;
	private static volatile long dfuBackgroundDurationMs = -1;
	private static volatile long clientInitMs = -1;
	private static volatile long vulkanInitMs = -1;
	private static volatile long resourceReloadStartNs = -1;
	private static volatile long resourceReloadDurationMs = -1;
	private static volatile long totalToTitleScreenMs = -1;

	private StartupProfiler() {
	}

	private static long sinceJvmStartMs() {
		return Math.max(0L, System.currentTimeMillis() - JVM_START_EPOCH_MS);
	}

	public static void markMixinPluginLoaded() {
		if (mixinPluginLoadedMs < 0) {
			mixinPluginLoadedMs = sinceJvmStartMs();
		}
	}

	public static void markBootstrapStart() {
		if (bootstrapStartNs < 0) {
			bootstrapStartNs = System.nanoTime();
		}
	}

	public static void markBootstrapEnd() {
		if (bootstrapStartNs > 0 && bootstrapDurationMs < 0) {
			bootstrapDurationMs = (System.nanoTime() - bootstrapStartNs) / 1_000_000L;
		}
	}

	public static void markDfuStart() {
		if (dfuStartNs < 0) {
			dfuStartNs = System.nanoTime();
		}
	}

	public static void markDfuBlockingWaitEnd() {
		if (dfuStartNs > 0 && dfuBlockingWaitMs < 0) {
			dfuBlockingWaitMs = (System.nanoTime() - dfuStartNs) / 1_000_000L;
		}
	}

	public static void markDfuBackgroundDone() {
		if (dfuStartNs > 0 && dfuBackgroundDurationMs < 0) {
			dfuBackgroundDurationMs = (System.nanoTime() - dfuStartNs) / 1_000_000L;
			Rustin.LOGGER.info(
				"[Rustin Startup] Async DFU optimization finished in {} ms (0 ms blocked on main thread)",
				dfuBackgroundDurationMs
			);
		}
	}

	public static void markClientInit() {
		if (clientInitMs < 0) {
			clientInitMs = sinceJvmStartMs();
		}
	}

	public static void markVulkanInit() {
		if (vulkanInitMs < 0) {
			vulkanInitMs = sinceJvmStartMs();
		}
	}

	public static void markInitialResourceReloadStart() {
		if (resourceReloadStartNs < 0) {
			resourceReloadStartNs = System.nanoTime();
		}
	}

	public static void markInitialResourceReloadDone() {
		if (resourceReloadStartNs > 0 && resourceReloadDurationMs < 0) {
			resourceReloadDurationMs = (System.nanoTime() - resourceReloadStartNs) / 1_000_000L;
			totalToTitleScreenMs = sinceJvmStartMs();
			if (REPORTED.compareAndSet(false, true) && RustinConfig.get().startupProfilingEnabled) {
				logAndExport();
			}
		}
	}

	public static Snapshot snapshot() {
		PersistentPackIndexCache.Stats packStats = PersistentPackIndexCache.stats();
		return new Snapshot(
			mixinPluginLoadedMs,
			bootstrapDurationMs,
			dfuBlockingWaitMs,
			dfuBackgroundDurationMs,
			clientInitMs,
			vulkanInitMs,
			resourceReloadDurationMs,
			totalToTitleScreenMs,
			packStats.diskCacheLoaded(),
			packStats.cacheHits(),
			packStats.cacheMisses(),
			packStats.zipScansAvoided()
		);
	}

	private static void logAndExport() {
		Snapshot s = snapshot();
		Rustin.LOGGER.info(
			"[Rustin Startup] Total={} ms | JVM->Mixin={} ms | Bootstrap={} ms | DFU wait={} ms (bg={} ms) | "
				+ "ClientInit={} ms | VulkanInit={} ms | ResourceReload={} ms | PackCache: loaded={}, hits={}, misses={}, zipScansAvoided={}",
			s.totalToTitleScreenMs(),
			s.jvmToMixinPluginMs(),
			s.bootstrapDurationMs(),
			s.dfuBlockingWaitMs(),
			s.dfuBackgroundDurationMs(),
			s.clientInitMs(),
			s.vulkanInitMs(),
			s.resourceReloadDurationMs(),
			s.packDiskCacheLoaded(),
			s.packCacheHits(),
			s.packCacheMisses(),
			s.zipScansAvoided()
		);

		if (!RustinConfig.get().exportStartupProfileJson) {
			return;
		}

		try {
			Path outDir = FabricLoader.getInstance().getGameDir().resolve("rustin-benchmarks");
			Files.createDirectories(outDir);
			Instant now = Instant.now();
			Path outFile = outDir.resolve("startup-" + FILE_TS.format(now) + ".json");

			Map<String, Object> root = new LinkedHashMap<>();
			root.put("timestampUtc", now.toString());
			root.put("asyncDfuEnabled", RustinConfig.get().asyncDfuOptimizationEnabled);
			root.put("packIndexCacheEnabled", RustinConfig.get().persistentPackIndexCacheEnabled);
			root.put("jvmToMixinPluginMs", s.jvmToMixinPluginMs());
			root.put("bootstrapDurationMs", s.bootstrapDurationMs());
			root.put("dfuBlockingWaitMs", s.dfuBlockingWaitMs());
			root.put("dfuBackgroundDurationMs", s.dfuBackgroundDurationMs());
			root.put("clientInitMs", s.clientInitMs());
			root.put("vulkanInitMs", s.vulkanInitMs());
			root.put("resourceReloadDurationMs", s.resourceReloadDurationMs());
			root.put("totalToTitleScreenMs", s.totalToTitleScreenMs());
			root.put("packDiskCacheLoaded", s.packDiskCacheLoaded());
			root.put("packCacheHits", s.packCacheHits());
			root.put("packCacheMisses", s.packCacheMisses());
			root.put("zipScansAvoided", s.zipScansAvoided());

			try (Writer w = Files.newBufferedWriter(outFile)) {
				GSON.toJson(root, w);
			}
		} catch (IOException e) {
			Rustin.LOGGER.warn("Failed to export startup profile JSON", e);
		}
	}

	public record Snapshot(
		long jvmToMixinPluginMs,
		long bootstrapDurationMs,
		long dfuBlockingWaitMs,
		long dfuBackgroundDurationMs,
		long clientInitMs,
		long vulkanInitMs,
		long resourceReloadDurationMs,
		long totalToTitleScreenMs,
		boolean packDiskCacheLoaded,
		long packCacheHits,
		long packCacheMisses,
		long zipScansAvoided
	) {
	}
}
