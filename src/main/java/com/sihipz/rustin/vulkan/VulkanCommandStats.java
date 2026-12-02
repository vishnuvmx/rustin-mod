package com.sihipz.rustin.vulkan;

import java.util.concurrent.atomic.LongAdder;

public final class VulkanCommandStats {
	private static final LongAdder skippedPipelines = new LongAdder();
	private static final LongAdder skippedUniforms = new LongAdder();
	private static final LongAdder skippedVertexBuffers = new LongAdder();
	private static final LongAdder skippedIndexBuffers = new LongAdder();
	private static final LongAdder skippedScissors = new LongAdder();

	private VulkanCommandStats() {
	}

	public static void recordSkippedPipeline() {
		skippedPipelines.increment();
	}

	public static void recordSkippedUniform() {
		skippedUniforms.increment();
	}

	public static void recordSkippedVertexBuffer() {
		skippedVertexBuffers.increment();
	}

	public static void recordSkippedIndexBuffer() {
		skippedIndexBuffers.increment();
	}

	public static void recordSkippedScissor() {
		skippedScissors.increment();
	}

	public static void reset() {
		skippedPipelines.reset();
		skippedUniforms.reset();
		skippedVertexBuffers.reset();
		skippedIndexBuffers.reset();
		skippedScissors.reset();
	}

	public static Snapshot snapshot() {
		return new Snapshot(
			skippedPipelines.sum(),
			skippedUniforms.sum(),
			skippedVertexBuffers.sum(),
			skippedIndexBuffers.sum(),
			skippedScissors.sum()
		);
	}

	public record Snapshot(
		long skippedPipelines,
		long skippedUniforms,
		long skippedVertexBuffers,
		long skippedIndexBuffers,
		long skippedScissors
	) {
		public long totalSkipped() {
			return skippedPipelines + skippedUniforms + skippedVertexBuffers + skippedIndexBuffers + skippedScissors;
		}
	}
}
