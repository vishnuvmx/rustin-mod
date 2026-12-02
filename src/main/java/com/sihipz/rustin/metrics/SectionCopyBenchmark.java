package com.sihipz.rustin.metrics;

import com.sihipz.rustin.nativebridge.RustinNative;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.List;

public final class SectionCopyBenchmark {
	private static final int SECTION_BLOCKS = 4096;
	private static final Direction[] DIRECTIONS = Direction.values();

	private SectionCopyBenchmark() {
	}

	public static Result run(ClientLevel level, BlockPos centerPos, int iterations) {
		int iters = Math.max(1, Math.min(iterations, 200));
		List<LevelChunkSection> sections = collectNearbyNonEmptySections(level, centerPos, 32);
		if (sections.isEmpty()) {
			return new Result(0, iters, 0, 0, 0, 0, 0, 0);
		}

		boolean nativeAvailable = RustinNative.isLoaded();
		long totalExtractNs = 0;
		long totalFfmCopyNs = 0;
		long totalVanillaVisNs = 0;
		long totalRustVisNs = 0;
		int parityChecks = 0;
		int parityMismatches = 0;

		try (Arena arena = Arena.ofConfined()) {
			MemorySegment blockIdsSrc = arena.allocate(ValueLayout.JAVA_INT, SECTION_BLOCKS);
			MemorySegment blockIdsDst = arena.allocate(ValueLayout.JAVA_INT, SECTION_BLOCKS);
			MemorySegment opaqueBits = arena.allocate(ValueLayout.JAVA_LONG, RustinNative.VISGRAPH_OPAQUE_WORDS);
			long[] opaqueWords = new long[RustinNative.VISGRAPH_OPAQUE_WORDS];

			BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();

			for (int iter = 0; iter < iters; iter++) {
				for (LevelChunkSection section : sections) {

					long t0 = System.nanoTime();
					java.util.Arrays.fill(opaqueWords, 0L);
					int idx = 0;
					for (int y = 0; y < 16; y++) {
						for (int z = 0; z < 16; z++) {
							for (int x = 0; x < 16; x++) {
								BlockState state = section.getBlockState(x, y, z);
								blockIdsSrc.setAtIndex(ValueLayout.JAVA_INT, idx, Block.getId(state));
								if (state.isSolidRender()) {
									opaqueWords[idx >> 6] |= (1L << (idx & 63));
								}
								idx++;
							}
						}
					}
					MemorySegment.copy(opaqueWords, 0, opaqueBits, ValueLayout.JAVA_LONG, 0, opaqueWords.length);
					totalExtractNs += (System.nanoTime() - t0);

					if (nativeAvailable) {
						long t1 = System.nanoTime();
						RustinNative.benchCopyU32(blockIdsSrc, blockIdsDst, SECTION_BLOCKS);
						totalFfmCopyNs += (System.nanoTime() - t1);
					}

					long t2 = System.nanoTime();
					VisGraph vanillaGraph = new VisGraph();
					for (int y = 0; y < 16; y++) {
						for (int z = 0; z < 16; z++) {
							for (int x = 0; x < 16; x++) {
								int bIdx = (y << 8) | (z << 4) | x;
								if ((opaqueWords[bIdx >> 6] & (1L << (bIdx & 63))) != 0L) {
									vanillaGraph.setOpaque(mutablePos.set(x, y, z));
								}
							}
						}
					}
					VisibilitySet vanillaSet = vanillaGraph.resolve();
					totalVanillaVisNs += (System.nanoTime() - t2);

					if (nativeAvailable) {
						long t3 = System.nanoTime();
						long rustMask = RustinNative.solveVisGraph(opaqueBits);
						totalRustVisNs += (System.nanoTime() - t3);

						if (iter == 0) {
							parityChecks++;
							long vanillaMask = packVisibilitySet(vanillaSet);
							if (vanillaMask != rustMask) {
								parityMismatches++;
							}
						}
					}
				}
			}
		}

		double totalRuns = (double) sections.size() * iters;
		return new Result(
			sections.size(),
			iters,
			(totalExtractNs / totalRuns) / 1_000.0,
			nativeAvailable ? (totalFfmCopyNs / totalRuns) / 1_000.0 : 0.0,
			(totalVanillaVisNs / totalRuns) / 1_000.0,
			nativeAvailable ? (totalRustVisNs / totalRuns) / 1_000.0 : 0.0,
			parityChecks,
			parityMismatches
		);
	}

	private static List<LevelChunkSection> collectNearbyNonEmptySections(
		ClientLevel level,
		BlockPos center,
		int maxSections
	) {
		List<LevelChunkSection> out = new ArrayList<>(maxSections);
		int baseChunkX = center.getX() >> 4;
		int baseChunkZ = center.getZ() >> 4;

		for (int radius = 0; radius <= 3 && out.size() < maxSections; radius++) {
			for (int dx = -radius; dx <= radius && out.size() < maxSections; dx++) {
				for (int dz = -radius; dz <= radius && out.size() < maxSections; dz++) {
					if (radius > 0 && Math.abs(dx) != radius && Math.abs(dz) != radius) {
						continue;
					}
					LevelChunk chunk = level.getChunkSource().getChunk(baseChunkX + dx, baseChunkZ + dz, false);
					if (chunk == null) {
						continue;
					}
					for (LevelChunkSection section : chunk.getSections()) {
						if (section != null && !section.hasOnlyAir()) {
							out.add(section);
							if (out.size() >= maxSections) {
								break;
							}
						}
					}
				}
			}
		}
		return out;
	}

	private static long packVisibilitySet(VisibilitySet set) {
		long mask = 0L;
		for (int from = 0; from < 6; from++) {
			for (int to = 0; to < 6; to++) {
				if (set.visibilityBetween(DIRECTIONS[from], DIRECTIONS[to])) {
					mask |= 1L << (from * 6 + to);
				}
			}
		}
		return mask;
	}

	public record Result(
		int sectionsSampled,
		int iterations,
		double avgExtractUs,
		double avgFfmCopyUs,
		double avgVanillaVisUs,
		double avgRustVisUs,
		int parityChecks,
		int parityMismatches
	) {
	}
}
