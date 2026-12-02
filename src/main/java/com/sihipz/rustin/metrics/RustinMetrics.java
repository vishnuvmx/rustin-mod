package com.sihipz.rustin.metrics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.sihipz.rustin.backend.VulkanGuard;
import com.sihipz.rustin.nativebridge.RustinNative;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public final class RustinMetrics {
	private static final int FRAME_RING_SIZE = 2048;
	private static final int SECTION_RING_SIZE = 4096;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
		.withZone(ZoneOffset.UTC);

	private static final long[] frameTimesNs = new long[FRAME_RING_SIZE];
	private static int frameWriteIdx = 0;
	private static int frameCount = 0;
	private static long totalFrames = 0;

	private static final long[] sectionCompileNs = new long[SECTION_RING_SIZE];
	private static int sectionWriteIdx = 0;
	private static int sectionCount = 0;
	private static long totalSectionsCompiled = 0;

	private static final Object SECTION_LOCK = new Object();

	private RustinMetrics() {
	}

	public static void recordFrameTimeNs(long ns) {
		if (ns <= 0) {
			return;
		}
		frameTimesNs[frameWriteIdx] = ns;
		frameWriteIdx = (frameWriteIdx + 1) % FRAME_RING_SIZE;
		if (frameCount < FRAME_RING_SIZE) {
			frameCount++;
		}
		totalFrames++;
	}

	public static void recordSectionCompileNs(long ns) {
		if (ns <= 0) {
			return;
		}
		synchronized (SECTION_LOCK) {
			sectionCompileNs[sectionWriteIdx] = ns;
			sectionWriteIdx = (sectionWriteIdx + 1) % SECTION_RING_SIZE;
			if (sectionCount < SECTION_RING_SIZE) {
				sectionCount++;
			}
			totalSectionsCompiled++;
		}
	}

	public static void reset() {
		frameWriteIdx = 0;
		frameCount = 0;
		totalFrames = 0;
		synchronized (SECTION_LOCK) {
			sectionWriteIdx = 0;
			sectionCount = 0;
			totalSectionsCompiled = 0;
		}
	}

	public static Snapshot snapshot() {
		int fCount = frameCount;
		long[] fCopy = new long[fCount];
		if (fCount > 0) {
			System.arraycopy(frameTimesNs, 0, fCopy, 0, fCount);
		}

		int sCount;
		long sTotal;
		long[] sCopy;
		synchronized (SECTION_LOCK) {
			sCount = sectionCount;
			sTotal = totalSectionsCompiled;
			sCopy = new long[sCount];
			if (sCount > 0) {
				System.arraycopy(sectionCompileNs, 0, sCopy, 0, sCount);
			}
		}

		double avgFrameMs = 0.0;
		double p99FrameMs = 0.0;
		if (fCount > 0) {
			long sum = 0;
			for (long v : fCopy) {
				sum += v;
			}
			avgFrameMs = (sum / (double) fCount) / 1_000_000.0;
			Arrays.sort(fCopy);
			int p99Idx = Math.min(fCount - 1, (int) Math.ceil(fCount * 0.99) - 1);
			p99FrameMs = fCopy[p99Idx] / 1_000_000.0;
		}

		double avgSectionUs = 0.0;
		double p50SectionUs = 0.0;
		double p95SectionUs = 0.0;
		double p99SectionUs = 0.0;
		if (sCount > 0) {
			long sum = 0;
			for (long v : sCopy) {
				sum += v;
			}
			avgSectionUs = (sum / (double) sCount) / 1_000.0;
			Arrays.sort(sCopy);
			p50SectionUs = sCopy[Math.min(sCount - 1, (int) Math.ceil(sCount * 0.50) - 1)] / 1_000.0;
			p95SectionUs = sCopy[Math.min(sCount - 1, (int) Math.ceil(sCount * 0.95) - 1)] / 1_000.0;
			p99SectionUs = sCopy[Math.min(sCount - 1, (int) Math.ceil(sCount * 0.99) - 1)] / 1_000.0;
		}

		return new Snapshot(
			fCount,
			totalFrames,
			avgFrameMs,
			avgFrameMs > 0 ? 1000.0 / avgFrameMs : 0.0,
			p99FrameMs,
			p99FrameMs > 0 ? 1000.0 / p99FrameMs : 0.0,
			sCount,
			sTotal,
			avgSectionUs,
			p50SectionUs,
			p95SectionUs,
			p99SectionUs
		);
	}

	public static Path exportJson(Path outputDir, String label) throws IOException {
		Files.createDirectories(outputDir);
		String safeLabel = (label == null || label.isBlank())
			? "baseline"
			: label.replaceAll("[^a-zA-Z0-9._-]", "_");
		Instant now = Instant.now();
		Path outFile = outputDir.resolve(FILE_TS.format(now) + "-" + safeLabel + ".json");

		Snapshot snap = snapshot();
		DeviceInfo info = VulkanGuard.getDeviceInfo();

		Map<String, Object> root = new LinkedHashMap<>();
		root.put("timestampUtc", now.toString());
		root.put("label", safeLabel);
		root.put("rustinState", VulkanGuard.getState().name());
		root.put("nativeLoaded", RustinNative.isLoaded());
		root.put("nativeAbiVersion", RustinNative.getAbiVersion());

		Map<String, Object> gpu = new LinkedHashMap<>();
		if (info != null) {
			gpu.put("backend", info.backendName());
			gpu.put("name", info.name());
			gpu.put("vendor", info.vendorName());
			gpu.put("type", info.type().name());
			gpu.put("driver", info.driverInfo());
		}
		root.put("gpu", gpu);

		Map<String, Object> frames = new LinkedHashMap<>();
		frames.put("sampleCount", snap.frameSamples());
		frames.put("totalFrames", snap.totalFrames());
		frames.put("avgFrameTimeMs", snap.avgFrameTimeMs());
		frames.put("avgFps", snap.avgFps());
		frames.put("onePercentLowFrameTimeMs", snap.onePercentLowFrameTimeMs());
		frames.put("onePercentLowFps", snap.onePercentLowFps());
		root.put("frames", frames);

		Map<String, Object> chunks = new LinkedHashMap<>();
		chunks.put("sampleCount", snap.sectionSamples());
		chunks.put("totalSectionsCompiled", snap.totalSectionsCompiled());
		chunks.put("avgCompileUs", snap.avgSectionCompileUs());
		chunks.put("p50CompileUs", snap.p50SectionCompileUs());
		chunks.put("p95CompileUs", snap.p95SectionCompileUs());
		chunks.put("p99CompileUs", snap.p99SectionCompileUs());
		root.put("chunkSectionRebuild", chunks);

		try (Writer writer = Files.newBufferedWriter(outFile)) {
			GSON.toJson(root, writer);
		}
		return outFile;
	}

	public record Snapshot(
		int frameSamples,
		long totalFrames,
		double avgFrameTimeMs,
		double avgFps,
		double onePercentLowFrameTimeMs,
		double onePercentLowFps,
		int sectionSamples,
		long totalSectionsCompiled,
		double avgSectionCompileUs,
		double p50SectionCompileUs,
		double p95SectionCompileUs,
		double p99SectionCompileUs
	) {
	}
}
