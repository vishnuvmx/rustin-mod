package com.sihipz.rustin.meshing;

import com.sihipz.rustin.backend.VulkanGuard;
import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.nativebridge.RustinNative;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.BitStorage;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

public final class SectionCompileContext {
	private static final int PADDED_LEN = 18;
	private static final int PADDED_SIZE = PADDED_LEN * PADDED_LEN * PADDED_LEN;
	private static final int SECTION_SIZE = 4096;
	private static final int MAX_LOCAL_PALETTE_BITS = 8;
	private static final int MAX_LOCAL_PALETTE_SIZE = 1 << MAX_LOCAL_PALETTE_BITS;
	private static final int MAX_LOCAL_RAW_WORDS = 512;

	private static final ThreadLocal<SectionCompileContext> LOCAL = ThreadLocal.withInitial(SectionCompileContext::new);

	private boolean active = false;
	private boolean hasFaceCullMask = false;
	private int originX;
	private int originY;
	private int originZ;
	private int generation = 1;

	private final int[] lightValues = new int[PADDED_SIZE];
	private final int[] lightGen = new int[PADDED_SIZE];
	private final float[] shadeValues = new float[PADDED_SIZE];
	private final int[] shadeGen = new int[PADDED_SIZE];

	private final byte[] fullOpaqueScratch = new byte[PADDED_SIZE];
	private final byte[] paletteOpaqueScratch = new byte[MAX_LOCAL_PALETTE_SIZE];
	private final byte[] exposedFaceMask = new byte[SECTION_SIZE];

	private final Arena nativeArena = Arena.ofAuto();
	private final MemorySegment fullOpaqueSeg = nativeArena.allocate(ValueLayout.JAVA_BYTE, PADDED_SIZE);
	private final MemorySegment exposedMaskSeg = nativeArena.allocate(ValueLayout.JAVA_BYTE, SECTION_SIZE);
	private final MemorySegment paletteOpaqueSeg = nativeArena.allocate(ValueLayout.JAVA_BYTE, MAX_LOCAL_PALETTE_SIZE);
	private final MemorySegment rawWordsSeg = nativeArena.allocate(ValueLayout.JAVA_LONG, MAX_LOCAL_RAW_WORDS);
	private final BlockPos.MutableBlockPos scratchPos = new BlockPos.MutableBlockPos();

	private SectionCompileContext() {
	}

	public static SectionCompileContext current() {
		return LOCAL.get();
	}

	public void begin(SectionPos sectionPos, RenderSectionRegion region) {
		if (!VulkanGuard.isActive()) {
			this.active = false;
			this.hasFaceCullMask = false;
			return;
		}
		RustinConfig cfg = RustinConfig.get();
		if (!cfg.sectionLightCacheEnabled && !cfg.nativeFaceCullPrepassEnabled) {
			this.active = false;
			this.hasFaceCullMask = false;
			return;
		}

		this.originX = sectionPos.minBlockX();
		this.originY = sectionPos.minBlockY();
		this.originZ = sectionPos.minBlockZ();
		this.generation++;
		if (this.generation == 0) {
			java.util.Arrays.fill(this.lightGen, 0);
			java.util.Arrays.fill(this.shadeGen, 0);
			this.generation = 1;
		}
		this.active = true;

		if (cfg.nativeFaceCullPrepassEnabled && RustinNative.isLoaded()) {
			if (!tryFillPaddedFast(sectionPos, region)) {
				fillPaddedFallback(region);
			}
			RustinNative.precomputeSectionFaceCull(this.fullOpaqueSeg, this.exposedMaskSeg);
			MemorySegment.copy(this.exposedMaskSeg, ValueLayout.JAVA_BYTE, 0, this.exposedFaceMask, 0, SECTION_SIZE);
			this.hasFaceCullMask = true;
		} else {
			this.hasFaceCullMask = false;
		}
	}

	private boolean tryFillPaddedFast(SectionPos sectionPos, RenderSectionRegion region) {
		int sx = sectionPos.x();
		int sy = sectionPos.y();
		int sz = sectionPos.z();

		SectionCopy center = region.getSection(sx, sy, sz);
		if (center == null || center.debug) {
			return false;
		}

		PalettedContainer<BlockState> container = center.section;
		if (container == null) {

			this.fullOpaqueSeg.fill((byte) 0);
			return true;
		}

		PalettedContainer.Data<BlockState> data = container.data;
		BitStorage storage = data.storage();
		int bits = storage.getBits();
		if (bits > MAX_LOCAL_PALETTE_BITS) {

			return false;
		}

		Palette<BlockState> palette = data.palette();
		int palSize = palette.getSize();
		if (palSize <= 0 || palSize > MAX_LOCAL_PALETTE_SIZE) {
			return false;
		}

		for (int i = 0; i < palSize; i++) {
			BlockState st = palette.valueFor(i);
			this.paletteOpaqueScratch[i] = isFullOpaque(st) ? (byte) 1 : (byte) 0;
		}
		MemorySegment.copy(this.paletteOpaqueScratch, 0, this.paletteOpaqueSeg, ValueLayout.JAVA_BYTE, 0, palSize);

		boolean unpacked;
		if (bits == 0) {
			unpacked = RustinNative.unpackPaletteOpaqueIntoPadded18(
				null,
				0L,
				0,
				this.paletteOpaqueSeg,
				palSize,
				this.fullOpaqueSeg
			);
		} else {
			long[] raw = storage.getRaw();
			if (raw.length > MAX_LOCAL_RAW_WORDS) {
				return false;
			}
			MemorySegment.copy(raw, 0, this.rawWordsSeg, ValueLayout.JAVA_LONG, 0, raw.length);
			unpacked = RustinNative.unpackPaletteOpaqueIntoPadded18(
				this.rawWordsSeg,
				raw.length,
				bits,
				this.paletteOpaqueSeg,
				palSize,
				this.fullOpaqueSeg
			);
		}
		if (!unpacked) {
			return false;
		}

		fillBorderY(region.getSection(sx, sy - 1, sz), 15, 0);
		fillBorderY(region.getSection(sx, sy + 1, sz), 0, 17);
		fillBorderZ(region.getSection(sx, sy, sz - 1), 15, 0);
		fillBorderZ(region.getSection(sx, sy, sz + 1), 0, 17);
		fillBorderX(region.getSection(sx - 1, sy, sz), 15, 0);
		fillBorderX(region.getSection(sx + 1, sy, sz), 0, 17);
		return true;
	}

	private void fillBorderY(SectionCopy neighbor, int localY, int paddedY) {
		PalettedContainer<BlockState> sec = (neighbor != null && !neighbor.debug) ? neighbor.section : null;
		int baseY = paddedY * PADDED_LEN * PADDED_LEN;
		if (sec == null) {
			for (int z = 0; z < 16; z++) {
				long off = baseY + (long) (z + 1) * PADDED_LEN + 1L;
				this.fullOpaqueSeg.asSlice(off, 16).fill((byte) 0);
			}
			return;
		}
		for (int z = 0; z < 16; z++) {
			int row = baseY + (z + 1) * PADDED_LEN + 1;
			for (int x = 0; x < 16; x++) {
				this.fullOpaqueSeg.set(ValueLayout.JAVA_BYTE, row + x, isFullOpaque(sec.get(x, localY, z)) ? (byte) 1 : (byte) 0);
			}
		}
	}

	private void fillBorderZ(SectionCopy neighbor, int localZ, int paddedZ) {
		PalettedContainer<BlockState> sec = (neighbor != null && !neighbor.debug) ? neighbor.section : null;
		int zOff = paddedZ * PADDED_LEN + 1;
		if (sec == null) {
			for (int y = 0; y < 16; y++) {
				long off = (long) (y + 1) * PADDED_LEN * PADDED_LEN + zOff;
				this.fullOpaqueSeg.asSlice(off, 16).fill((byte) 0);
			}
			return;
		}
		for (int y = 0; y < 16; y++) {
			int row = (y + 1) * PADDED_LEN * PADDED_LEN + zOff;
			for (int x = 0; x < 16; x++) {
				this.fullOpaqueSeg.set(ValueLayout.JAVA_BYTE, row + x, isFullOpaque(sec.get(x, y, localZ)) ? (byte) 1 : (byte) 0);
			}
		}
	}

	private void fillBorderX(SectionCopy neighbor, int localX, int paddedX) {
		PalettedContainer<BlockState> sec = (neighbor != null && !neighbor.debug) ? neighbor.section : null;
		if (sec == null) {
			for (int y = 0; y < 16; y++) {
				int yBase = (y + 1) * PADDED_LEN * PADDED_LEN + paddedX;
				for (int z = 0; z < 16; z++) {
					this.fullOpaqueSeg.set(ValueLayout.JAVA_BYTE, yBase + (z + 1) * PADDED_LEN, (byte) 0);
				}
			}
			return;
		}
		for (int y = 0; y < 16; y++) {
			int yBase = (y + 1) * PADDED_LEN * PADDED_LEN + paddedX;
			for (int z = 0; z < 16; z++) {
				this.fullOpaqueSeg.set(ValueLayout.JAVA_BYTE, yBase + (z + 1) * PADDED_LEN, isFullOpaque(sec.get(localX, y, z)) ? (byte) 1 : (byte) 0);
			}
		}
	}

	private void fillPaddedFallback(RenderSectionRegion region) {
		int idx = 0;
		int ox = this.originX - 1;
		int oy = this.originY - 1;
		int oz = this.originZ - 1;
		BlockPos.MutableBlockPos pos = this.scratchPos;
		for (int py = 0; py < PADDED_LEN; py++) {
			int wy = oy + py;
			for (int pz = 0; pz < PADDED_LEN; pz++) {
				int wz = oz + pz;
				for (int px = 0; px < PADDED_LEN; px++) {
					BlockState state = region.getBlockState(pos.set(ox + px, wy, wz));
					this.fullOpaqueScratch[idx++] = isFullOpaque(state) ? (byte) 1 : (byte) 0;
				}
			}
		}
		MemorySegment.copy(this.fullOpaqueScratch, 0, this.fullOpaqueSeg, ValueLayout.JAVA_BYTE, 0, PADDED_SIZE);
	}

	private static boolean isFullOpaque(BlockState state) {
		return state != null && state.canOcclude() && state.isSolidRender();
	}

	public void end() {
		this.active = false;
		this.hasFaceCullMask = false;
	}

	public boolean isLightCacheActive() {
		return this.active && RustinConfig.get().sectionLightCacheEnabled;
	}

	public int paddedIndex(int x, int y, int z) {
		int px = x - this.originX + 1;
		int py = y - this.originY + 1;
		int pz = z - this.originZ + 1;
		if ((px | py | pz) < 0 || px >= PADDED_LEN || py >= PADDED_LEN || pz >= PADDED_LEN) {
			return -1;
		}
		return (py * PADDED_LEN + pz) * PADDED_LEN + px;
	}

	public boolean hasLight(int paddedIdx) {
		return this.lightGen[paddedIdx] == this.generation;
	}

	public int getLight(int paddedIdx) {
		return this.lightValues[paddedIdx];
	}

	public void putLight(int paddedIdx, int value) {
		this.lightValues[paddedIdx] = value;
		this.lightGen[paddedIdx] = this.generation;
	}

	public boolean hasShade(int paddedIdx) {
		return this.shadeGen[paddedIdx] == this.generation;
	}

	public float getShade(int paddedIdx) {
		return this.shadeValues[paddedIdx];
	}

	public void putShade(int paddedIdx, float value) {
		this.shadeValues[paddedIdx] = value;
		this.shadeGen[paddedIdx] = this.generation;
	}

	public boolean isTriviallyOccluded(BlockState state, Direction direction, BlockPos neighborPos) {
		if (!this.hasFaceCullMask) {
			return false;
		}
		if (!isFullOpaque(state)) {
			return false;
		}
		int bx = neighborPos.getX() - direction.getStepX() - this.originX;
		int by = neighborPos.getY() - direction.getStepY() - this.originY;
		int bz = neighborPos.getZ() - direction.getStepZ() - this.originZ;
		if ((bx | by | bz) < 0 || bx >= 16 || by >= 16 || bz >= 16) {
			return false;
		}
		int innerIdx = (by << 8) | (bz << 4) | bx;
		return (this.exposedFaceMask[innerIdx] & (1 << direction.ordinal())) == 0;
	}

	public boolean isCompletelyBuried(BlockState state, BlockPos pos) {
		if (!this.hasFaceCullMask) {
			return false;
		}
		if (!isFullOpaque(state)) {
			return false;
		}
		int bx = pos.getX() - this.originX;
		int by = pos.getY() - this.originY;
		int bz = pos.getZ() - this.originZ;
		if ((bx | by | bz) < 0 || bx >= 16 || by >= 16 || bz >= 16) {
			return false;
		}
		int innerIdx = (by << 8) | (bz << 4) | bx;
		return this.exposedFaceMask[innerIdx] == 0;
	}
}
