# Rustin — Mod Compatibility & Backend Behavior

## Graphics Backend Rules
- **Vulkan (Minecraft 26.3 RenderPearl `VulkanBackend`):** Full optimization suite active.
- **OpenGL (`GlBackend` fallback):** Rustin detects `"OpenGL"` in `RenderSystem.initRenderer(GpuDevice)` and disables itself cleanly (`DISABLED_NON_VULKAN`) with a single diagnostic warning, zero active hooks, and zero crashes.
- **Configurable minimum requirements:** Extra Vulkan extension gates can be configured in `config/rustin.json` (`requiredVulkanExtensions`) without modifying code if Mojang's 26.3 snapshot feature sets shift.

## Mod Compatibility Matrix

Compatibility is enforced at **both** class-load time (`RustinMixinPlugin`) and runtime (`ModCompat`):

| Mod | Status | Automatic Behavior |
| :--- | :--- | :--- |
| **Sodium / Embeddium** | **Compatible (Coexists)** | `RustinMixinPlugin` skips overlapping terrain meshing, `VisGraph`, `Octree`/frustum culling, and `BlockModelLighter` mixins so Sodium owns chunk rendering. Rustin keeps `VulkanRenderPassMixin`, `LightmapMixin`, `CloudRendererMixin`, `ShadowFeatureRendererMixin`, and `PostChainMixin` active. |
| **Iris / Oculus / Vitrail** | **Compatible (Coexists)** | `RustinMixinPlugin` skips `LightmapMixin` and `ShadowFeatureRendererMixin` so shaderpacks retain full control over lightmaps and shadow passes. |
| **VulkanMod** | **Incompatible (Clean Disable)** | VulkanMod replaces Mojang's RenderPearl Vulkan backend completely. Rustin skips all rendering mixins and enters `DISABLED_MOD_CONFLICT` with a clear log message. |
| **ImmediatelyFast** | **Compatible** | Coexists alongside `VulkanRenderPassMixin` state deduplication. |
| **Lithium / FerriteCore / ModernFix** | **Compatible** | Server/game-logic and memory mods do not overlap with Rustin's client Vulkan rendering layer. |

## Runtime Configuration (`config/rustin.json`)

Every optimization subsystem can be toggled independently in `config/rustin.json` and reloaded in-game with `/rustin config reload`:
- `enabled` — master switch (requires restart to re-initialize native bridge if started disabled)
- `nativeVisGraphEnabled`
- `nativeFrustumCullingEnabled`
- `lightmapCachingEnabled`
- `sectionLightCacheEnabled`
- `nativeFaceCullPrepassEnabled`
- `vulkanRenderPassDedupEnabled`
- `nativeCloudMeshingEnabled`
- `shadowOptimizationEnabled`
- `postProcessOptimizationEnabled`
- `requiredVulkanExtensions`
- `logBackendDiagnostics`
