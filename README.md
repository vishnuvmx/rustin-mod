<div align="center">

<img src="rustin.png" alt="Rustin" width="420" />

### Hybrid Java 25 / Rust Rendering & Startup Optimization Mod for Minecraft 26.3 (Vulkan Only)

[![Minecraft](https://img.shields.io/badge/Minecraft-26.3-62B47A?style=for-the-badge&logo=minecraft&logoColor=white)](https://www.minecraft.net/)
[![Fabric](https://img.shields.io/badge/Fabric-Loader_%E2%89%A50.19.0-DBD0B4?style=for-the-badge)](https://fabricmc.net/)
[![Rust](https://img.shields.io/badge/Rust-Native_Core-DEA584?style=for-the-badge&logo=rust&logoColor=black)](https://www.rust-lang.org/)
[![Java](https://img.shields.io/badge/Java-25_(FFM_API)-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Vulkan](https://img.shields.io/badge/Vulkan-Only-AC162C?style=for-the-badge&logo=vulkan&logoColor=white)](https://www.vulkan.org/)

</div>

---

**Rustin** is a client-side performance mod for **Minecraft Java Edition 26.3** targeting Mojang's **RenderPearl Vulkan backend**. Java handles Fabric integration, world access, and mod compatibility while **Rust (`rustin-core`)** handles data-parallel CPU work across a batched **Java 25 Foreign Function & Memory (FFM)** boundary—with **zero visual changes** from vanilla.

> See [COMPATIBILITY.md](COMPATIBILITY.md) for the mod compatibility matrix and backend fallback rules.

---

## Features

### Vulkan Rendering Optimizations (100% Vanilla Visual Parity)
- **Vulkan-Only with Clean Self-Disable:** Detects the active RenderPearl backend in `RenderSystem.initRenderer(GpuDevice)`. If Minecraft falls back to OpenGL, Rustin disables itself cleanly and logs why—no crash, no partial hooks.
- **Terrain & Chunk Rendering:**
  - Native Rust 16×16×16 `VisGraph` solver over reusable off-heap buffers.
  - Combined Rust frustum culling + `isClose` tagging + front-to-back Early-Z chunk sorting in a single batched FFM call.
  - Bulk `PalettedContainer` bit-storage unpacking in Rust, completely buried-block skipping before `tesselateBlock`, and fast full-opaque face culling.
  - `VulkanRenderPass` state deduplication eliminating redundant `vkCmdBindPipeline`, `vkCmdPushDescriptorSet`, `vkCmdBindVertexBuffers`, `vkCmdBindIndexBuffer`, and `vkCmdSetScissor` calls.
- **Lighting & Ambient Occlusion:** Bit-exact `Lightmap` dirty-check caching (skips redundant Vulkan lightmap passes) and an O(1) direct-indexed 18×18×18 flat section light/shade cache replacing vanilla's 100-entry linked hash maps.
- **Clouds, Shadows & Post-Processing:** Zero-copy native Rust cloud meshing writing directly into mapped Vulkan staging buffers, early degenerate shadow-submission skipping + Rust sphere caster culling, and no-op `PostChain` frame-graph skipping.

### Startup & World-Load Optimizations
- **Non-Blocking Parallel DFU:** Runs DataFixerUpper optimization in parallel on `Util.backgroundExecutor()` without blocking window creation (100% data-migration safe; automatically yields to ModernFix/LazyDFU).
- **Persistent Pack Index Cache:** Eliminates repeated `O(listeners × entries)` ZIP/JAR scans across reloads, verified in a single batched Rust **FNV-1a64** checksum call with automatic invalidation on mod, version, or pack changes, plus per-reload directory caching for unzipped packs.
- **Faster "Loading Terrain..." World Entry:** Async singleplayer RSA keypair generation and configurable blocking `PLAYER_SPAWN` radius (`3×3` default vs. vanilla `7×7`, streaming surrounding chunks right after spawn).

### Mod Compatibility
- Automatically coexists with **Sodium / Embeddium** (yields terrain/culling hooks while keeping Vulkan render-pass dedup, lightmap, cloud, shadow, post-process, and startup optimizations active), **Iris / Oculus / Vitrail** (yields lightmap & shadow hooks), **ModernFix / LazyDFU**, **ImmediatelyFast**, **Lithium**, and **FerriteCore**.
- Cleanly self-disables if **VulkanMod** is detected.

---

## Installation

1. Install **Minecraft 26.3** with **Fabric Loader `>= 0.19.0`** and **Fabric API** for 26.3.
2. Drop `rustin-1.0.0.jar` into your `mods/` folder.
3. Add `--enable-native-access=ALL-UNNAMED` to your launcher's **JVM Arguments**.
4. Set **Options → Video Settings → Graphics Backend** to **Vulkan**.
5. *(Optional, Java 25)* Speed up JVM class-loading even further using Java 25's built-in AOT cache:
   - Launch once with `-XX:AOTCacheOutput=mc263.aot` and quit at the title screen.
   - Replace with `-XX:AOTCache=mc263.aot` for all subsequent launches.

---

## In-Game Commands

| Command | Description |
| :--- | :--- |
| `/rustin status` | Backend/GPU info, ABI version, FPS & 1% lows, chunk compile timings, Vulkan skipped binds, and compat notes |
| `/rustin startup` | Phase-by-phase startup breakdown and persistent pack-cache hit/miss stats |
| `/rustin bench [iterations]` | Benchmarks Java → off-heap extraction, FFM copy speed, and vanilla vs. Rust `VisGraph` speed & parity |
| `/rustin metrics reset` | Resets rolling frame, chunk-compile, and Vulkan counters |
| `/rustin metrics export <label>` | Exports a JSON benchmark report to `rustin-benchmarks/` |
| `/rustin capture <label>` | Captures a PNG screenshot + camera/GPU metadata JSON to `rustin-parity/` |
| `/rustin config reload` | Reloads `config/rustin.json` and re-applies mod compatibility overrides |

---

## Building & Testing

### Prerequisites
- **JDK 25**
- **Rust toolchain** (`cargo` + `rustc`; on Windows, either MSVC Build Tools or `stable-x86_64-pc-windows-gnu` with MinGW `gcc`)

### Build the Mod (Compiles Rust + Bundles Native Library + Builds Fabric JAR)
```bash
./gradlew build
```
Optional Gradle properties:
- `-PrustinDebugNative=true` — build `rustin-core` in debug mode instead of release.
- `-PrustinCargoToolchain=<toolchain>` — override the Cargo toolchain (e.g. `stable-x86_64-pc-windows-gnu`).

### Run Rust Unit Tests
```bash
cd native
cargo test
```
*(On Windows without MSVC `link.exe`, use `cargo +stable-x86_64-pc-windows-gnu test`.)*

### Run Client & Visual Parity Diff
```bash
./gradlew runClient
./gradlew parityDiff -Pbaseline=path/to/vanilla.png -Pcandidate=path/to/rustin.png -PdiffOut=diff.png
```
Optional dev AOT cache flags for `runClient`: `-PrustinAotRecord=true` (once) and `-PrustinAotUse=true`.

---

## Project Layout

- `src/main/java/com/sihipz/rustin/` — Fabric client mod, `VulkanGuard`, `RustinConfig`, Java 25 FFM `RustinNative` bridge, `ModCompat`, startup profiler & pack caches, metrics, parity CLI, and mixins.
- `native/rustin-core/` — Rust `cdylib`/`rlib` crate with batched C-ABI kernels and unit tests.
- `COMPATIBILITY.md` — Mod compatibility matrix and Vulkan/OpenGL backend behavior.
