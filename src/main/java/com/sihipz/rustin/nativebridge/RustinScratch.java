package com.sihipz.rustin.nativebridge;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

public final class RustinScratch {
	private static final ThreadLocal<RustinScratch> LOCAL = ThreadLocal.withInitial(RustinScratch::new);

	private final Arena fixedArena = Arena.ofAuto();
	private final MemorySegment visOpaqueBits = fixedArena.allocate(ValueLayout.JAVA_LONG, RustinNative.VISGRAPH_OPAQUE_WORDS);
	private final MemorySegment frustumPlanes = fixedArena.allocate(ValueLayout.JAVA_FLOAT, 24);

	private Arena cullArena;
	private MemorySegment sectionOrigins;
	private MemorySegment cullFlags;
	private MemorySegment cullSortedPacked;
	private int cullCapacity = 0;

	private RustinScratch() {
	}

	public static RustinScratch current() {
		return LOCAL.get();
	}

	public MemorySegment visOpaqueBits() {
		return visOpaqueBits;
	}

	public MemorySegment frustumPlanes() {
		return frustumPlanes;
	}

	public void ensureCullCapacity(int count) {
		if (count <= cullCapacity) {
			return;
		}
		int newCap = Math.max(256, Integer.highestOneBit(count - 1) << 1);
		cullArena = Arena.ofAuto();
		sectionOrigins = cullArena.allocate(ValueLayout.JAVA_INT, (long) newCap * 3L);
		cullFlags = cullArena.allocate(ValueLayout.JAVA_BYTE, newCap);
		cullSortedPacked = cullArena.allocate(ValueLayout.JAVA_INT, newCap);
		cullCapacity = newCap;
	}

	public MemorySegment sectionOrigins() {
		return sectionOrigins;
	}

	public MemorySegment cullFlags() {
		return cullFlags;
	}

	public MemorySegment cullSortedPacked() {
		return cullSortedPacked;
	}
}
