package com.sihipz.rustin.nativebridge;

import com.sihipz.rustin.Rustin;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

public final class RustinNative {
	public static final int EXPECTED_ABI_VERSION = 1;
	public static final int VISGRAPH_OPAQUE_WORDS = 64;

	private static volatile boolean loaded = false;
	private static volatile int abiVersion = -1;
	private static volatile String loadFailureReason = null;

	private static Arena libraryArena;
	private static MethodHandle mhAbiVersion;
	private static MethodHandle mhVisGraphSolve;
	private static MethodHandle mhBenchCopyU32;
	private static MethodHandle mhDiffRgba;
	private static MethodHandle mhCullSectionsFrustum;
	private static MethodHandle mhPrecomputeSectionFaceCull;
	private static MethodHandle mhBlendAoLights;
	private static MethodHandle mhSortIndicesByDistSq;
	private static MethodHandle mhBuildCloudMesh;
	private static MethodHandle mhCullShadowCasters;
	private static MethodHandle mhCullAndSortSectionsFrustum;
	private static MethodHandle mhUnpackPaletteOpaqueIntoPadded18;
	private static MethodHandle mhHashBytesFnv1a64;
	private static MethodHandle mhGenerateMipmap2x2Rgba;

	private RustinNative() {
	}

	public static boolean isLoaded() {
		return loaded;
	}

	public static int getAbiVersion() {
		return abiVersion;
	}

	public static String getLoadFailureReason() {
		return loadFailureReason;
	}

	public static synchronized boolean tryLoad() {
		if (loaded) {
			return true;
		}

		try {
			Path libraryPath = resolveLibraryPath();
			Arena arena = Arena.ofShared();
			SymbolLookup lookup = SymbolLookup.libraryLookup(libraryPath, arena);
			Linker linker = Linker.nativeLinker();

			MethodHandle abiHandle = bind(
				linker,
				lookup,
				"rustin_abi_version",
				FunctionDescriptor.of(ValueLayout.JAVA_INT)
			);

			int nativeAbi = (int) abiHandle.invokeExact();
			if (nativeAbi != EXPECTED_ABI_VERSION) {
				arena.close();
				loadFailureReason = "Native ABI mismatch: expected " + EXPECTED_ABI_VERSION + ", got " + nativeAbi;
				Rustin.LOGGER.error("Rustin native bridge failed: {}", loadFailureReason);
				return false;
			}

			MethodHandle visHandle = bind(
				linker,
				lookup,
				"rustin_visgraph_solve",
				FunctionDescriptor.of(
					ValueLayout.JAVA_LONG,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG
				)
			);

			MethodHandle benchCopyHandle = bind(
				linker,
				lookup,
				"rustin_bench_copy_u32",
				FunctionDescriptor.of(
					ValueLayout.JAVA_LONG,
					ValueLayout.ADDRESS,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG
				)
			);

			MethodHandle diffRgbaHandle = bind(
				linker,
				lookup,
				"rustin_diff_rgba",
				FunctionDescriptor.of(
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS,
					ValueLayout.ADDRESS,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG,
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS
				)
			);

			MethodHandle cullFrustumHandle = bind(
				linker,
				lookup,
				"rustin_cull_sections_frustum",
				FunctionDescriptor.of(
					ValueLayout.JAVA_LONG,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_DOUBLE,
					ValueLayout.JAVA_DOUBLE,
					ValueLayout.JAVA_DOUBLE,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG,
					ValueLayout.ADDRESS
				)
			);

			MethodHandle precomputeFaceCullHandle = bind(
				linker,
				lookup,
				"rustin_precompute_section_face_cull",
				FunctionDescriptor.of(
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS,
					ValueLayout.ADDRESS
				)
			);

			MethodHandle blendAoLightsHandle = bind(
				linker,
				lookup,
				"rustin_blend_ao_lights",
				FunctionDescriptor.of(
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG
				)
			);

			MethodHandle sortByDistHandle = bind(
				linker,
				lookup,
				"rustin_sort_indices_by_dist_sq",
				FunctionDescriptor.of(
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.JAVA_LONG,
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS
				)
			);

			MethodHandle buildCloudMeshHandle = bind(
				linker,
				lookup,
				"rustin_build_cloud_mesh",
				FunctionDescriptor.of(
					ValueLayout.JAVA_LONG,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_INT,
					ValueLayout.JAVA_INT,
					ValueLayout.JAVA_INT,
					ValueLayout.JAVA_INT,
					ValueLayout.JAVA_INT,
					ValueLayout.JAVA_INT,
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG
				)
			);

			MethodHandle cullShadowCastersHandle = bind(
				linker,
				lookup,
				"rustin_cull_shadow_casters",
				FunctionDescriptor.of(
					ValueLayout.JAVA_LONG,
					ValueLayout.ADDRESS,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.ADDRESS
				)
			);

			MethodHandle cullAndSortHandle = bind(
				linker,
				lookup,
				"rustin_cull_and_sort_sections_frustum",
				FunctionDescriptor.of(
					ValueLayout.JAVA_LONG,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_DOUBLE,
					ValueLayout.JAVA_DOUBLE,
					ValueLayout.JAVA_DOUBLE,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.JAVA_FLOAT,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG,
					ValueLayout.ADDRESS
				)
			);

			MethodHandle unpackPaletteHandle = bind(
				linker,
				lookup,
				"rustin_unpack_palette_opaque_into_padded18",
				FunctionDescriptor.of(
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG,
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG,
					ValueLayout.ADDRESS
				)
			);

			MethodHandle hashFnv1a64Handle = bind(
				linker,
				lookup,
				"rustin_hash_bytes_fnv1a64",
				FunctionDescriptor.of(
					ValueLayout.JAVA_LONG,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_LONG
				)
			);

			MethodHandle mipmap2x2Handle = bind(
				linker,
				lookup,
				"rustin_generate_mipmap_2x2_rgba",
				FunctionDescriptor.of(
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS,
					ValueLayout.JAVA_INT,
					ValueLayout.JAVA_INT,
					ValueLayout.ADDRESS
				)
			);

			libraryArena = arena;
			mhAbiVersion = abiHandle;
			mhVisGraphSolve = visHandle;
			mhBenchCopyU32 = benchCopyHandle;
			mhDiffRgba = diffRgbaHandle;
			mhCullSectionsFrustum = cullFrustumHandle;
			mhPrecomputeSectionFaceCull = precomputeFaceCullHandle;
			mhBlendAoLights = blendAoLightsHandle;
			mhSortIndicesByDistSq = sortByDistHandle;
			mhBuildCloudMesh = buildCloudMeshHandle;
			mhCullShadowCasters = cullShadowCastersHandle;
			mhCullAndSortSectionsFrustum = cullAndSortHandle;
			mhUnpackPaletteOpaqueIntoPadded18 = unpackPaletteHandle;
			mhHashBytesFnv1a64 = hashFnv1a64Handle;
			mhGenerateMipmap2x2Rgba = mipmap2x2Handle;
			abiVersion = nativeAbi;
			loadFailureReason = null;
			loaded = true;
			return true;
		} catch (Throwable t) {
			loadFailureReason = t.getClass().getSimpleName() + ": " + t.getMessage();
			Rustin.LOGGER.error("Failed to load rustin_core native library: {}", loadFailureReason, t);
			return false;
		}
	}

	public static long solveVisGraph(MemorySegment opaqueBitsSegment) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			return (long) mhVisGraphSolve.invokeExact(opaqueBitsSegment, (long) VISGRAPH_OPAQUE_WORDS);
		} catch (Throwable t) {
			throw new RuntimeException("rustin_visgraph_solve failed", t);
		}
	}

	public static long benchCopyU32(MemorySegment src, MemorySegment dst, long count) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			return (long) mhBenchCopyU32.invokeExact(src, dst, count);
		} catch (Throwable t) {
			throw new RuntimeException("rustin_bench_copy_u32 failed", t);
		}
	}

	public static boolean diffRgba(
		MemorySegment imgA,
		MemorySegment imgB,
		MemorySegment diffOutOrNull,
		long pixelCount,
		int channelTolerance,
		MemorySegment outStats4U64
	) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		MemorySegment diffPtr = diffOutOrNull != null ? diffOutOrNull : MemorySegment.NULL;
		try {
			int ok = (int) mhDiffRgba.invokeExact(imgA, imgB, diffPtr, pixelCount, channelTolerance, outStats4U64);
			return ok != 0;
		} catch (Throwable t) {
			throw new RuntimeException("rustin_diff_rgba failed", t);
		}
	}

	public static int cullSectionsFrustum(
		MemorySegment planes24F32,
		double camX,
		double camY,
		double camZ,
		float centerX,
		float centerY,
		float centerZ,
		float closeDist,
		MemorySegment sectionOriginsI32,
		int count,
		MemorySegment outFlagsU8
	) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			return (int) (long) mhCullSectionsFrustum.invokeExact(
				planes24F32,
				camX,
				camY,
				camZ,
				centerX,
				centerY,
				centerZ,
				closeDist,
				sectionOriginsI32,
				(long) count,
				outFlagsU8
			);
		} catch (Throwable t) {
			throw new RuntimeException("rustin_cull_sections_frustum failed", t);
		}
	}

	public static int precomputeSectionFaceCull(MemorySegment fullOpaque18, MemorySegment exposedMask16) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			return (int) mhPrecomputeSectionFaceCull.invokeExact(fullOpaque18, exposedMask16);
		} catch (Throwable t) {
			throw new RuntimeException("rustin_precompute_section_face_cull failed", t);
		}
	}

	public static boolean blendAoLights(MemorySegment inLights4U32, MemorySegment outLightsU32, long count) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			return ((int) mhBlendAoLights.invokeExact(inLights4U32, outLightsU32, count)) != 0;
		} catch (Throwable t) {
			throw new RuntimeException("rustin_blend_ao_lights failed", t);
		}
	}

	public static boolean sortIndicesByDistSq(
		MemorySegment centers3F32,
		float camX,
		float camY,
		float camZ,
		int count,
		boolean descending,
		MemorySegment outIndicesU32
	) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			int ok = (int) mhSortIndicesByDistSq.invokeExact(
				centers3F32,
				camX,
				camY,
				camZ,
				(long) count,
				descending ? 1 : 0,
				outIndicesU32
			);
			return ok != 0;
		} catch (Throwable t) {
			throw new RuntimeException("rustin_sort_indices_by_dist_sq failed", t);
		}
	}

	public static int buildCloudMesh(
		MemorySegment cellsU64,
		int texWidth,
		int texHeight,
		int relCamPosOrdinal,
		int cellX,
		int cellZ,
		boolean extruded,
		int radius,
		MemorySegment outBufU8
	) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			return (int) (long) mhBuildCloudMesh.invokeExact(
				cellsU64,
				texWidth,
				texHeight,
				relCamPosOrdinal,
				cellX,
				cellZ,
				extruded ? 1 : 0,
				radius,
				outBufU8,
				outBufU8.byteSize()
			);
		} catch (Throwable t) {
			throw new RuntimeException("rustin_build_cloud_mesh failed", t);
		}
	}

	public static int cullShadowCasters(
		MemorySegment planes24F32,
		MemorySegment spheres4F32,
		int count,
		float maxDistSq,
		MemorySegment outVisibleU8
	) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			return (int) (long) mhCullShadowCasters.invokeExact(
				planes24F32,
				spheres4F32,
				(long) count,
				maxDistSq,
				outVisibleU8
			);
		} catch (Throwable t) {
			throw new RuntimeException("rustin_cull_shadow_casters failed", t);
		}
	}

	public static int cullAndSortSectionsFrustum(
		MemorySegment planes24F32,
		double camX,
		double camY,
		double camZ,
		float centerX,
		float centerY,
		float centerZ,
		float closeDist,
		MemorySegment sectionOriginsI32,
		int count,
		MemorySegment outSortedPackedU32
	) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			return (int) (long) mhCullAndSortSectionsFrustum.invokeExact(
				planes24F32,
				camX,
				camY,
				camZ,
				centerX,
				centerY,
				centerZ,
				closeDist,
				sectionOriginsI32,
				(long) count,
				outSortedPackedU32
			);
		} catch (Throwable t) {
			throw new RuntimeException("rustin_cull_and_sort_sections_frustum failed", t);
		}
	}

	public static boolean unpackPaletteOpaqueIntoPadded18(
		MemorySegment rawWordsOrNull,
		long rawWordsLen,
		int bits,
		MemorySegment paletteOpaqueU8,
		long paletteLen,
		MemorySegment fullOpaque18Out
	) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		MemorySegment rawPtr = rawWordsOrNull != null ? rawWordsOrNull : MemorySegment.NULL;
		try {
			int ok = (int) mhUnpackPaletteOpaqueIntoPadded18.invokeExact(
				rawPtr,
				rawWordsLen,
				bits,
				paletteOpaqueU8,
				paletteLen,
				fullOpaque18Out
			);
			return ok != 0;
		} catch (Throwable t) {
			throw new RuntimeException("rustin_unpack_palette_opaque_into_padded18 failed", t);
		}
	}

	public static long hashBytesFnv1a64(MemorySegment data, long len) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			return (long) mhHashBytesFnv1a64.invokeExact(data, len);
		} catch (Throwable t) {
			throw new RuntimeException("rustin_hash_bytes_fnv1a64 failed", t);
		}
	}

	public static boolean generateMipmap2x2Rgba(MemorySegment src, int srcW, int srcH, MemorySegment dst) {
		if (!loaded) {
			throw new IllegalStateException("Rustin native library is not loaded");
		}
		try {
			return ((int) mhGenerateMipmap2x2Rgba.invokeExact(src, srcW, srcH, dst)) != 0;
		} catch (Throwable t) {
			throw new RuntimeException("rustin_generate_mipmap_2x2_rgba failed", t);
		}
	}

	private static MethodHandle bind(
		Linker linker,
		SymbolLookup lookup,
		String symbol,
		FunctionDescriptor descriptor
	) {
		MemorySegment address = lookup.find(symbol)
			.orElseThrow(() -> new UnsatisfiedLinkError("Missing native symbol: " + symbol));
		return linker.downcallHandle(address, descriptor);
	}

	private static Path resolveLibraryPath() throws IOException {
		String override = System.getProperty("rustin.native.path");
		if (override != null && !override.isBlank()) {
			Path path = Path.of(override).toAbsolutePath();
			if (!Files.isRegularFile(path)) {
				throw new IOException("rustin.native.path does not exist: " + path);
			}
			return path;
		}

		Platform platform = Platform.detect();
		String resourcePath = "/natives/" + platform.classifier + "/" + platform.libFileName;
		try (InputStream in = RustinNative.class.getResourceAsStream(resourcePath)) {
			if (in == null) {
				throw new IOException("Bundled native library not found on classpath: " + resourcePath);
			}
			Path tempDir = Files.createTempDirectory("rustin-native-");
			Path extracted = tempDir.resolve(platform.libFileName);
			Files.copy(in, extracted, StandardCopyOption.REPLACE_EXISTING);
			extracted.toFile().deleteOnExit();
			tempDir.toFile().deleteOnExit();
			return extracted;
		}
	}

	private record Platform(String classifier, String libFileName) {
		static Platform detect() {
			String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			String archName = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);

			String arch;
			if (archName.contains("aarch64") || archName.contains("arm64")) {
				arch = "aarch64";
			} else if (archName.contains("64")) {
				arch = "x86_64";
			} else {
				arch = archName;
			}

			if (osName.contains("win")) {
				return new Platform("windows-" + arch, "rustin_core.dll");
			} else if (osName.contains("mac") || osName.contains("darwin")) {
				return new Platform("macos-" + arch, "librustin_core.dylib");
			} else {
				return new Platform("linux-" + arch, "librustin_core.so");
			}
		}
	}
}
