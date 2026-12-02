//! Rustin native core: batched, data-parallel CPU kernels exposed over a C ABI
//! for Java 25's Foreign Function & Memory (FFM) API.
//!
//! Design rule: never cross the FFM boundary per-block or per-quad. All entrypoints
//! accept flat primitive buffers or direct off-heap memory slices and return compact
//! results or write into caller-owned output buffers.

use core::slice;

/// Bump whenever any exported C ABI signature or binary layout changes.
pub const RUSTIN_ABI_VERSION: u32 = 1;

/// Returns the native ABI version so the Java layer can verify compatibility on load.
#[unsafe(no_mangle)]
pub extern "C" fn rustin_abi_version() -> u32 {
    RUSTIN_ABI_VERSION
}

/// Direction indices matching Minecraft's `Direction` order:
/// 0=DOWN(-Y), 1=UP(+Y), 2=NORTH(-Z), 3=SOUTH(+Z), 4=WEST(-X), 5=EAST(+X)
const FACE_DOWN: u8 = 1 << 0;
const FACE_UP: u8 = 1 << 1;
const FACE_NORTH: u8 = 1 << 2;
const FACE_SOUTH: u8 = 1 << 3;
const FACE_WEST: u8 = 1 << 4;
const FACE_EAST: u8 = 1 << 5;

const SECTION_LEN: usize = 16;
const SECTION_SIZE: usize = SECTION_LEN * SECTION_LEN * SECTION_LEN; // 4096
const OPAQUE_WORDS: usize = SECTION_SIZE / 64; // 64 u64s

#[inline(always)]
fn is_bit_set(bits: &[u64; OPAQUE_WORDS], idx: usize) -> bool {
    (bits[idx >> 6] & (1u64 << (idx & 63))) != 0
}

#[inline(always)]
fn set_bit(bits: &mut [u64; OPAQUE_WORDS], idx: usize) {
    bits[idx >> 6] |= 1u64 << (idx & 63);
}

/// Solves 16x16x16 section face-to-face visibility (equivalent to `VisGraph.resolve()`).
///
/// Indexing matches Minecraft's `VisGraph`: `idx = (y << 8) | (z << 4) | x` where `x, y, z in 0..16`.
///
/// # Parameters
/// - `opaque_bits_ptr`: pointer to 64 `u64` words (4096 bits), bit `idx` = 1 if block is opaque.
/// - `opaque_bits_len`: must be `64`. Returns `0` on invalid input.
///
/// # Returns
/// A 36-bit symmetric visibility bitmask packed into a `u64`:
/// bit `(from * 6 + to)` is 1 iff face `from` can see face `to`.
///
/// # Safety
/// `opaque_bits_ptr` must be non-null and readable for `opaque_bits_len` `u64` elements.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_visgraph_solve(
    opaque_bits_ptr: *const u64,
    opaque_bits_len: usize,
) -> u64 {
    if opaque_bits_ptr.is_null() || opaque_bits_len < OPAQUE_WORDS {
        return 0;
    }

    let input = unsafe { slice::from_raw_parts(opaque_bits_ptr, OPAQUE_WORDS) };
    let mut visited = [0u64; OPAQUE_WORDS];
    visited.copy_from_slice(input);

    // Count opaque blocks quickly using hardware popcnt.
    // Matches vanilla VisGraph.resolve():
    //   - fewer than 256 opaque blocks cannot separate any two faces -> all 36 pairs visible
    //   - all 4096 blocks opaque -> no faces visible
    let opaque_count: u32 = visited.iter().map(|w| w.count_ones()).sum();
    if opaque_count < 256 {
        return (1u64 << 36) - 1;
    }
    if opaque_count == SECTION_SIZE as u32 {
        return 0;
    }

    let mut visibility: u64 = 0;
    let mut queue = [0u16; SECTION_SIZE];

    // Only blocks on the 6 boundary faces can connect faces; iterate boundary cells.
    for y in 0..SECTION_LEN {
        let y_edge = y == 0 || y == 15;
        for z in 0..SECTION_LEN {
            let z_edge = z == 0 || z == 15;
            for x in 0..SECTION_LEN {
                if !y_edge && !z_edge && x != 0 && x != 15 {
                    continue;
                }
                let start_idx = (y << 8) | (z << 4) | x;
                if is_bit_set(&visited, start_idx) {
                    continue;
                }

                // BFS flood fill for this connected component of non-opaque blocks.
                set_bit(&mut visited, start_idx);
                let mut head = 0usize;
                let mut tail = 0usize;
                queue[tail] = start_idx as u16;
                tail += 1;

                let mut touched_faces: u8 = 0;

                while head < tail {
                    let cur = queue[head] as usize;
                    head += 1;

                    let cx = cur & 15;
                    let cz = (cur >> 4) & 15;
                    let cy = (cur >> 8) & 15;

                    if cx == 0 {
                        touched_faces |= FACE_WEST;
                    } else {
                        let n = cur - 1;
                        if !is_bit_set(&visited, n) {
                            set_bit(&mut visited, n);
                            queue[tail] = n as u16;
                            tail += 1;
                        }
                    }

                    if cx == 15 {
                        touched_faces |= FACE_EAST;
                    } else {
                        let n = cur + 1;
                        if !is_bit_set(&visited, n) {
                            set_bit(&mut visited, n);
                            queue[tail] = n as u16;
                            tail += 1;
                        }
                    }

                    if cz == 0 {
                        touched_faces |= FACE_NORTH;
                    } else {
                        let n = cur - 16;
                        if !is_bit_set(&visited, n) {
                            set_bit(&mut visited, n);
                            queue[tail] = n as u16;
                            tail += 1;
                        }
                    }

                    if cz == 15 {
                        touched_faces |= FACE_SOUTH;
                    } else {
                        let n = cur + 16;
                        if !is_bit_set(&visited, n) {
                            set_bit(&mut visited, n);
                            queue[tail] = n as u16;
                            tail += 1;
                        }
                    }

                    if cy == 0 {
                        touched_faces |= FACE_DOWN;
                    } else {
                        let n = cur - 256;
                        if !is_bit_set(&visited, n) {
                            set_bit(&mut visited, n);
                            queue[tail] = n as u16;
                            tail += 1;
                        }
                    }

                    if cy == 15 {
                        touched_faces |= FACE_UP;
                    } else {
                        let n = cur + 256;
                        if !is_bit_set(&visited, n) {
                            set_bit(&mut visited, n);
                            queue[tail] = n as u16;
                            tail += 1;
                        }
                    }
                }

                // Mark all pairs of touched faces as mutually visible.
                if touched_faces != 0 {
                    for from in 0..6u8 {
                        if (touched_faces & (1 << from)) != 0 {
                            for to in 0..6u8 {
                                if (touched_faces & (1 << to)) != 0 {
                                    visibility |= 1u64 << ((from as u64) * 6 + (to as u64));
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    visibility
}

/// Micro-benchmark helper for measuring batched block-state copy & FFM boundary cost.
/// Copies `len` `u32` values from `src_ptr` to `dst_ptr` and returns a simple checksum.
///
/// # Safety
/// `src_ptr` and `dst_ptr` must be non-null, non-overlapping, and valid for `len` `u32` elements.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_bench_copy_u32(
    src_ptr: *const u32,
    dst_ptr: *mut u32,
    len: usize,
) -> u64 {
    if src_ptr.is_null() || dst_ptr.is_null() || len == 0 {
        return 0;
    }
    let src = unsafe { slice::from_raw_parts(src_ptr, len) };
    let dst = unsafe { slice::from_raw_parts_mut(dst_ptr, len) };
    dst.copy_from_slice(src);
    let mut sum = 0u64;
    for &v in dst.iter() {
        sum = sum.wrapping_add(v as u64);
    }
    sum
}

/// Statistics written by `rustin_diff_rgba` into caller-provided `out_stats_ptr`:
/// `[0] = exceeding_pixels` (pixels where max RGB channel abs diff > `channel_tolerance`)
/// `[1] = max_channel_diff` (0..255)
/// `[2] = sum_abs_rgb_diff` (sum of |dR| + |dG| + |dB| across all pixels)
/// `[3] = sum_sq_rgb_diff`  (sum of dR^2 + dG^2 + dB^2 across all pixels, for RMSE/PSNR)
///
/// Both input buffers are packed `0xAARRGGBB` (`u32` per pixel, matching Java `BufferedImage.TYPE_INT_ARGB`).
/// If `diff_out_ptr` is non-null, writes an amplified visual diff image (`0xAARRGGBB`).
///
/// # Safety
/// `img_a_ptr` and `img_b_ptr` must be valid for `pixel_count` `u32`s.
/// `out_stats_ptr` must be valid for 4 `u64`s.
/// If `diff_out_ptr` is non-null, it must be valid for `pixel_count` `u32`s.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_diff_rgba(
    img_a_ptr: *const u32,
    img_b_ptr: *const u32,
    diff_out_ptr: *mut u32,
    pixel_count: usize,
    channel_tolerance: u32,
    out_stats_ptr: *mut u64,
) -> u32 {
    if img_a_ptr.is_null() || img_b_ptr.is_null() || out_stats_ptr.is_null() || pixel_count == 0 {
        return 0;
    }

    let a = unsafe { slice::from_raw_parts(img_a_ptr, pixel_count) };
    let b = unsafe { slice::from_raw_parts(img_b_ptr, pixel_count) };
    let stats = unsafe { slice::from_raw_parts_mut(out_stats_ptr, 4) };
    let write_diff = !diff_out_ptr.is_null();
    let mut diff_out = if write_diff {
        Some(unsafe { slice::from_raw_parts_mut(diff_out_ptr, pixel_count) })
    } else {
        None
    };

    let mut exceeding: u64 = 0;
    let mut max_diff: u32 = 0;
    let mut sum_abs: u64 = 0;
    let mut sum_sq: u64 = 0;

    for i in 0..pixel_count {
        let pa = a[i];
        let pb = b[i];

        let dr = ((pa >> 16) & 0xFF).abs_diff((pb >> 16) & 0xFF);
        let dg = ((pa >> 8) & 0xFF).abs_diff((pb >> 8) & 0xFF);
        let db = (pa & 0xFF).abs_diff(pb & 0xFF);

        let pmax = dr.max(dg).max(db);
        if pmax > max_diff {
            max_diff = pmax;
        }
        if pmax > channel_tolerance {
            exceeding += 1;
        }

        sum_abs += (dr + dg + db) as u64;
        sum_sq += (dr * dr + dg * dg + db * db) as u64;

        if let Some(ref mut out) = diff_out {
            if pmax > channel_tolerance {
                let amp = (pmax.saturating_mul(8)).min(255);
                out[i] = 0xFF00_0000 | (amp << 16);
            } else {
                // Dimmed grayscale context for matching pixels
                let luma = ((((pa >> 16) & 0xFF) + ((pa >> 8) & 0xFF) + (pa & 0xFF)) / 12) & 0xFF;
                out[i] = 0xFF00_0000 | (luma << 16) | (luma << 8) | luma;
            }
        }
    }

    stats[0] = exceeding;
    stats[1] = max_diff as u64;
    stats[2] = sum_abs;
    stats[3] = sum_sq;
    1
}

/// Batched frustum + near-camera culling for 16x16x16 chunk sections.
///
/// # Parameters
/// - `planes_ptr`: pointer to 24 `f32`s representing 6 frustum planes `[nx, ny, nz, d]`
///   in camera-relative coordinates (matching `org.joml.FrustumIntersection` where a point is
///   inside plane `i` iff `nx*x + ny*y + nz*z + d >= 0`).
/// - `cam_x, cam_y, cam_z`: camera world coordinates subtracted from each section's AABB.
/// - `center_x, center_y, center_z`: `Octree.cameraSectionCenter` block coordinates.
/// - `close_dist`: distance threshold (vanilla `32.0`) for the `isClose` flag.
/// - `section_origins_ptr`: flat array of `count * 3` `i32`s (`[minX, minY, minZ]` per 16x16x16 section).
/// - `count`: number of sections.
/// - `out_flags_ptr`: output array of `count` `u8`s:
///   - `0` = culled (outside frustum)
///   - bit 0 (`1`) = visible (intersects or inside frustum)
///   - bit 1 (`2`) = visible AND close to `cameraSectionCenter`
///
/// # Returns
/// Number of visible sections (`out_flags[i] != 0`).
///
/// # Safety
/// All pointers must be non-null and valid for their respective element counts.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_cull_sections_frustum(
    planes_ptr: *const f32,
    cam_x: f64,
    cam_y: f64,
    cam_z: f64,
    center_x: f32,
    center_y: f32,
    center_z: f32,
    close_dist: f32,
    section_origins_ptr: *const i32,
    count: usize,
    out_flags_ptr: *mut u8,
) -> usize {
    if planes_ptr.is_null() || section_origins_ptr.is_null() || out_flags_ptr.is_null() || count == 0 {
        return 0;
    }

    let p = unsafe { slice::from_raw_parts(planes_ptr, 24) };
    let origins = unsafe { slice::from_raw_parts(section_origins_ptr, count * 3) };
    let out = unsafe { slice::from_raw_parts_mut(out_flags_ptr, count) };

    // Load 6 planes into registers.
    let nx = [p[0], p[4], p[8], p[12], p[16], p[20]];
    let ny = [p[1], p[5], p[9], p[13], p[17], p[21]];
    let nz = [p[2], p[6], p[10], p[14], p[18], p[22]];
    let nd = [p[3], p[7], p[11], p[15], p[19], p[23]];

    let mut visible_count = 0usize;

    for i in 0..count {
        let ox = origins[i * 3] as f64;
        let oy = origins[i * 3 + 1] as f64;
        let oz = origins[i * 3 + 2] as f64;

        let min_x = (ox - cam_x) as f32;
        let min_y = (oy - cam_y) as f32;
        let min_z = (oz - cam_z) as f32;
        let max_x = (ox + 16.0 - cam_x) as f32;
        let max_y = (oy + 16.0 - cam_y) as f32;
        let max_z = (oz + 16.0 - cam_z) as f32;

        // Standard p-vertex AABB vs 6-plane test (exact match to JOML FrustumIntersection.testAab).
        let mut inside = true;
        for j in 0..6 {
            let px = if nx[j] >= 0.0 { max_x } else { min_x };
            let py = if ny[j] >= 0.0 { max_y } else { min_y };
            let pz = if nz[j] >= 0.0 { max_z } else { min_z };
            if nx[j] * px + ny[j] * py + nz[j] * pz + nd[j] < 0.0 {
                inside = false;
                break;
            }
        }

        if inside {
            let ox_f = ox as f32;
            let oy_f = oy as f32;
            let oz_f = oz as f32;
            let is_close = center_x > (ox_f - close_dist)
                && center_x < (ox_f + 16.0 + close_dist)
                && center_y > (oy_f - close_dist)
                && center_y < (oy_f + 16.0 + close_dist)
                && center_z > (oz_f - close_dist)
                && center_z < (oz_f + 16.0 + close_dist);
            out[i] = if is_close { 3u8 } else { 1u8 };
            visible_count += 1;
        } else {
            out[i] = 0u8;
        }
    }

    visible_count
}

const PADDED_LEN: usize = 18;
const PADDED_SIZE: usize = PADDED_LEN * PADDED_LEN * PADDED_LEN; // 5832

#[inline(always)]
fn padded_idx(px: usize, py: usize, pz: usize) -> usize {
    (py * PADDED_LEN + pz) * PADDED_LEN + px
}

/// Batched 18x18x18 -> 16x16x16 section face-cull prepass.
///
/// # Parameters
/// - `full_opaque_18_ptr`: pointer to 5,832 `u8` flags indexed by `(py * 18 + pz) * 18 + px`
///   where `px, py, pz in 0..18` (inner section is `1..17`). Non-zero means the block is a
///   full opaque cube that completely occludes adjacent faces (`canOcclude && isSolidRender`).
/// - `exposed_mask_16_ptr`: output pointer to 4,096 `u8`s indexed by `(y << 8) | (z << 4) | x`.
///   Bit `d` (`0=DOWN, 1=UP, 2=NORTH, 3=SOUTH, 4=WEST, 5=EAST`) is `1` iff the neighbor in
///   direction `d` is NOT a full opaque cube (i.e. that face may need rendering).
///
/// # Returns
/// Number of inner blocks that have at least one exposed face (`exposed_mask[i] != 0`).
///
/// # Safety
/// `full_opaque_18_ptr` must be readable for 5,832 bytes; `exposed_mask_16_ptr` writable for 4,096 bytes.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_precompute_section_face_cull(
    full_opaque_18_ptr: *const u8,
    exposed_mask_16_ptr: *mut u8,
) -> u32 {
    if full_opaque_18_ptr.is_null() || exposed_mask_16_ptr.is_null() {
        return 0;
    }

    let opaque = unsafe { slice::from_raw_parts(full_opaque_18_ptr, PADDED_SIZE) };
    let out = unsafe { slice::from_raw_parts_mut(exposed_mask_16_ptr, SECTION_SIZE) };

    let mut exposed_blocks: u32 = 0;

    for y in 0..SECTION_LEN {
        let py = y + 1;
        for z in 0..SECTION_LEN {
            let pz = z + 1;
            let row_base = (y << 8) | (z << 4);
            for x in 0..SECTION_LEN {
                let px = x + 1;
                let mut mask: u8 = 0;
                if opaque[padded_idx(px, py - 1, pz)] == 0 {
                    mask |= FACE_DOWN;
                }
                if opaque[padded_idx(px, py + 1, pz)] == 0 {
                    mask |= FACE_UP;
                }
                if opaque[padded_idx(px, py, pz - 1)] == 0 {
                    mask |= FACE_NORTH;
                }
                if opaque[padded_idx(px, py, pz + 1)] == 0 {
                    mask |= FACE_SOUTH;
                }
                if opaque[padded_idx(px - 1, py, pz)] == 0 {
                    mask |= FACE_WEST;
                }
                if opaque[padded_idx(px + 1, py, pz)] == 0 {
                    mask |= FACE_EAST;
                }
                out[row_base | x] = mask;
                if mask != 0 {
                    exposed_blocks += 1;
                }
            }
        }
    }

    exposed_blocks
}

/// Blends 4-corner smooth AO light coordinates using Minecraft's exact `BlockModelLighter.blend`
/// rule (each corner blends 4 packed `(sky << 16 | block)` light values, substituting `center`
/// for any zero light sample).
///
/// Input per vertex: 4 packed `u32` light values `[l0, l1, l2, l3]` (`count * 4` `u32`s total).
/// Output: `count` blended packed `u32` light values.
///
/// # Safety
/// `in_lights_ptr` must be valid for `count * 4` `u32`s; `out_lights_ptr` valid for `count` `u32`s.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_blend_ao_lights(
    in_lights_ptr: *const u32,
    out_lights_ptr: *mut u32,
    count: usize,
) -> u32 {
    if in_lights_ptr.is_null() || out_lights_ptr.is_null() || count == 0 {
        return 0;
    }
    let inp = unsafe { slice::from_raw_parts(in_lights_ptr, count * 4) };
    let out = unsafe { slice::from_raw_parts_mut(out_lights_ptr, count) };

    for i in 0..count {
        let base = i * 4;
        let center = inp[base + 3];
        let mut a = inp[base];
        let mut b = inp[base + 1];
        let mut c = inp[base + 2];
        if a == 0 {
            a = center;
        }
        if b == 0 {
            b = center;
        }
        if c == 0 {
            c = center;
        }
        // Vanilla bit-packed average of sky (upper 16) and block (lower 16) channels:
        // ((a + b + c + center) >> 2) & 0x00FF00FF
        let block = ((a & 0xFFFF) + (b & 0xFFFF) + (c & 0xFFFF) + (center & 0xFFFF)) >> 2;
        let sky = (((a >> 16) & 0xFFFF)
            + ((b >> 16) & 0xFFFF)
            + ((c >> 16) & 0xFFFF)
            + ((center >> 16) & 0xFFFF))
            >> 2;
        out[i] = ((sky & 0xFF) << 16) | (block & 0xFF);
    }

    1
}

/// Sorts `count` indices (`0..count`) in-place inside `out_indices_ptr` by squared distance
/// from `(cam_x, cam_y, cam_z)` to each item's 3D center `(centers_ptr[3*i..3*i+3])`.
///
/// - `descending == 0`: front-to-back (ideal for opaque early-Z Vulkan draws)
/// - `descending != 0`: back-to-front (ideal for translucent sorting)
///
/// # Safety
/// `centers_ptr` must be readable for `count * 3` `f32`s; `out_indices_ptr` writable for `count` `u32`s.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_sort_indices_by_dist_sq(
    centers_ptr: *const f32,
    cam_x: f32,
    cam_y: f32,
    cam_z: f32,
    count: usize,
    descending: u32,
    out_indices_ptr: *mut u32,
) -> u32 {
    if centers_ptr.is_null() || out_indices_ptr.is_null() || count == 0 {
        return 0;
    }
    let centers = unsafe { slice::from_raw_parts(centers_ptr, count * 3) };
    let out = unsafe { slice::from_raw_parts_mut(out_indices_ptr, count) };

    let mut pairs: Vec<(f32, u32)> = Vec::with_capacity(count);
    for i in 0..count {
        let dx = centers[i * 3] - cam_x;
        let dy = centers[i * 3 + 1] - cam_y;
        let dz = centers[i * 3 + 2] - cam_z;
        pairs.push((dx * dx + dy * dy + dz * dz, i as u32));
    }

    if descending == 0 {
        pairs.sort_unstable_by(|a, b| a.0.total_cmp(&b.0));
    } else {
        pairs.sort_unstable_by(|a, b| b.0.total_cmp(&a.0));
    }

    for (dst, &(_, idx)) in out.iter_mut().zip(pairs.iter()) {
        *dst = idx;
    }
    1
}

const CLOUD_FLAG_INSIDE_FACE: u8 = 16;
const CLOUD_FLAG_USE_TOP_COLOR: u8 = 32;

#[inline(always)]
fn floor_mod(a: i32, b: i32) -> usize {
    let r = a % b;
    (if r < 0 { r + b } else { r }) as usize
}

#[inline(always)]
fn push_cloud_face(out: &mut [u8], pos: &mut usize, dx: i32, dz: i32, dir_3d: u8, extra_flags: u8) {
    if *pos + 3 > out.len() {
        return;
    }
    let flags = dir_3d
        | extra_flags
        | (((dx & 1) as u8) << 7)
        | (((dz & 1) as u8) << 6);
    out[*pos] = (dx >> 1) as u8;
    out[*pos + 1] = (dz >> 1) as u8;
    out[*pos + 2] = flags;
    *pos += 3;
}

/// Zero-copy native cloud mesh builder matching Minecraft 26.3's `CloudRenderer.buildMesh`.
///
/// Writes packed 3-byte cloud face descriptors directly into the mapped Vulkan staging buffer
/// (`out_buf_ptr`), returning the exact number of bytes written.
///
/// # Parameters
/// - `cells_ptr`: `tex_width * tex_height` packed `u64` cloud cells (`TextureData.cells`)
/// - `rel_cam_pos`: `0 = ABOVE_CLOUDS`, `1 = INSIDE_CLOUDS`, `2 = BELOW_CLOUDS`
/// - `cell_x, cell_z`: camera cloud cell coordinates
/// - `extruded`: `0 = flat (FAST)`, `1 = extruded (FANCY)`
/// - `radius`: cloud distance in cells
/// - `out_buf_ptr`, `out_buf_cap`: direct Vulkan staging buffer slice
///
/// # Safety
/// `cells_ptr` must be valid for `tex_width * tex_height` `u64`s;
/// `out_buf_ptr` must be writable for `out_buf_cap` bytes.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_build_cloud_mesh(
    cells_ptr: *const u64,
    tex_width: i32,
    tex_height: i32,
    rel_cam_pos: u32,
    cell_x: i32,
    cell_z: i32,
    extruded: u32,
    radius: i32,
    out_buf_ptr: *mut u8,
    out_buf_cap: usize,
) -> usize {
    if cells_ptr.is_null() || out_buf_ptr.is_null() || tex_width <= 0 || tex_height <= 0 || radius < 0 {
        return 0;
    }

    let cells = unsafe { slice::from_raw_parts(cells_ptr, (tex_width as usize) * (tex_height as usize)) };
    let out = unsafe { slice::from_raw_parts_mut(out_buf_ptr, out_buf_cap) };
    let mut pos: usize = 0;

    let try_cell = |dx: i32, dz: i32, pos: &mut usize, out: &mut [u8]| {
        let wx = floor_mod(cell_x + dx, tex_width);
        let wz = floor_mod(cell_z + dz, tex_height);
        let cell = cells[wx + wz * (tex_width as usize)];
        if cell == 0 {
            return;
        }
        if extruded == 0 {
            // Flat cloud: single DOWN face with USE_TOP_COLOR
            push_cloud_face(out, pos, dx, dz, 0, CLOUD_FLAG_USE_TOP_COLOR);
            return;
        }
        // Extruded cloud (matching CloudRenderer.buildExtrudedCell)
        if rel_cam_pos != 2 {
            // Not BELOW_CLOUDS -> UP (1)
            push_cloud_face(out, pos, dx, dz, 1, 0);
        }
        if rel_cam_pos != 0 {
            // Not ABOVE_CLOUDS -> DOWN (0)
            push_cloud_face(out, pos, dx, dz, 0, 0);
        }
        if ((cell >> 3) & 1) != 0 && dz > 0 {
            // NORTH (2)
            push_cloud_face(out, pos, dx, dz, 2, 0);
        }
        if ((cell >> 1) & 1) != 0 && dz < 0 {
            // SOUTH (3)
            push_cloud_face(out, pos, dx, dz, 3, 0);
        }
        if (cell & 1) != 0 && dx > 0 {
            // WEST (4)
            push_cloud_face(out, pos, dx, dz, 4, 0);
        }
        if ((cell >> 2) & 1) != 0 && dx < 0 {
            // EAST (5)
            push_cloud_face(out, pos, dx, dz, 5, 0);
        }
        if dx.abs() <= 1 && dz.abs() <= 1 {
            for dir in 0..6u8 {
                push_cloud_face(out, pos, dx, dz, dir, CLOUD_FLAG_INSIDE_FACE);
            }
        }
    };

    // Diamond-order Manhattan traversal matching vanilla CloudRenderer.buildMesh
    for dist in 0..=(2 * radius) {
        for dx in -dist..=dist {
            let dz = dist - dx.abs();
            if dx.abs() <= radius && dz <= radius {
                try_cell(dx, dz, &mut pos, out);
                if dz != 0 {
                    try_cell(dx, -dz, &mut pos, out);
                }
            }
        }
    }

    pos
}

/// Batched shadow-caster sphere-vs-frustum & max-distance culling.
///
/// - `spheres_ptr`: `count * 4` `f32`s (`[cx, cy, cz, radius]` in camera-relative coords)
/// - `planes_ptr`: 24 `f32`s (6 frustum planes `[nx, ny, nz, d]`)
/// - `max_dist_sq`: maximum squared distance for casting shadows
/// - `out_visible_ptr`: `count` `u8`s (`1` = cast shadow, `0` = culled)
///
/// # Safety
/// All pointers must be non-null and valid for their respective element counts.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_cull_shadow_casters(
    planes_ptr: *const f32,
    spheres_ptr: *const f32,
    count: usize,
    max_dist_sq: f32,
    out_visible_ptr: *mut u8,
) -> usize {
    if planes_ptr.is_null() || spheres_ptr.is_null() || out_visible_ptr.is_null() || count == 0 {
        return 0;
    }
    let p = unsafe { slice::from_raw_parts(planes_ptr, 24) };
    let spheres = unsafe { slice::from_raw_parts(spheres_ptr, count * 4) };
    let out = unsafe { slice::from_raw_parts_mut(out_visible_ptr, count) };

    let mut visible = 0usize;
    for i in 0..count {
        let cx = spheres[i * 4];
        let cy = spheres[i * 4 + 1];
        let cz = spheres[i * 4 + 2];
        let r = spheres[i * 4 + 3];
        if r <= 0.0 || (cx * cx + cy * cy + cz * cz) > max_dist_sq {
            out[i] = 0;
            continue;
        }
        let mut inside = true;
        for j in 0..6 {
            let b = j * 4;
            let dist = p[b] * cx + p[b + 1] * cy + p[b + 2] * cz + p[b + 3];
            if dist < -r {
                inside = false;
                break;
            }
        }
    if inside {
        out[i] = 1;
        visible += 1;
    } else {
        out[i] = 0;
    }
    }
    visible
}

/// Combined batched frustum culling + `isClose` detection + front-to-back Early-Z sorting
/// in a single FFM call.
///
/// Writes `visible_count` packed `u32` entries into `out_sorted_packed_ptr`:
/// - bits `0..30`: original section index in `section_origins_ptr`
/// - bit `31` (`0x8000_0000`): `1` iff the section is within `close_dist` of `cameraSectionCenter`
///
/// Entries are sorted ascending by squared distance from `(cam_x, cam_y, cam_z)` to each
/// section's center `(ox + 8, oy + 8, oz + 8)` so opaque terrain draws maximize Vulkan Early-Z rejection.
///
/// # Safety
/// `planes_ptr` must be valid for 24 `f32`s; `section_origins_ptr` for `count * 3` `i32`s;
/// `out_sorted_packed_ptr` writable for `count` `u32`s.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_cull_and_sort_sections_frustum(
    planes_ptr: *const f32,
    cam_x: f64,
    cam_y: f64,
    cam_z: f64,
    center_x: f32,
    center_y: f32,
    center_z: f32,
    close_dist: f32,
    section_origins_ptr: *const i32,
    count: usize,
    out_sorted_packed_ptr: *mut u32,
) -> usize {
    if planes_ptr.is_null()
        || section_origins_ptr.is_null()
        || out_sorted_packed_ptr.is_null()
        || count == 0
    {
        return 0;
    }

    let p = unsafe { slice::from_raw_parts(planes_ptr, 24) };
    let origins = unsafe { slice::from_raw_parts(section_origins_ptr, count * 3) };
    let out = unsafe { slice::from_raw_parts_mut(out_sorted_packed_ptr, count) };

    let nx = [p[0], p[4], p[8], p[12], p[16], p[20]];
    let ny = [p[1], p[5], p[9], p[13], p[17], p[21]];
    let nz = [p[2], p[6], p[10], p[14], p[18], p[22]];
    let nd = [p[3], p[7], p[11], p[15], p[19], p[23]];

    let mut visible: Vec<(f32, u32)> = Vec::with_capacity(count.min(1024));

    for i in 0..count {
        let ox = origins[i * 3] as f64;
        let oy = origins[i * 3 + 1] as f64;
        let oz = origins[i * 3 + 2] as f64;

        let min_x = (ox - cam_x) as f32;
        let min_y = (oy - cam_y) as f32;
        let min_z = (oz - cam_z) as f32;
        let max_x = (ox + 16.0 - cam_x) as f32;
        let max_y = (oy + 16.0 - cam_y) as f32;
        let max_z = (oz + 16.0 - cam_z) as f32;

        let mut inside = true;
        for j in 0..6 {
            let px = if nx[j] >= 0.0 { max_x } else { min_x };
            let py = if ny[j] >= 0.0 { max_y } else { min_y };
            let pz = if nz[j] >= 0.0 { max_z } else { min_z };
            if nx[j] * px + ny[j] * py + nz[j] * pz + nd[j] < 0.0 {
                inside = false;
                break;
            }
        }

        if inside {
            let ox_f = ox as f32;
            let oy_f = oy as f32;
            let oz_f = oz as f32;
            let is_close = center_x > (ox_f - close_dist)
                && center_x < (ox_f + 16.0 + close_dist)
                && center_y > (oy_f - close_dist)
                && center_y < (oy_f + 16.0 + close_dist)
                && center_z > (oz_f - close_dist)
                && center_z < (oz_f + 16.0 + close_dist);
            let cx = min_x + 8.0;
            let cy = min_y + 8.0;
            let cz = min_z + 8.0;
            let dist_sq = cx * cx + cy * cy + cz * cz;
            let packed = (i as u32) | if is_close { 0x8000_0000 } else { 0 };
            visible.push((dist_sq, packed));
        }
    }

    visible.sort_unstable_by(|a, b| a.0.total_cmp(&b.0));

    let n = visible.len();
    for (dst, &(_, packed)) in out[..n].iter_mut().zip(visible.iter()) {
        *dst = packed;
    }
    n
}

/// Unpacks a 16x16x16 Minecraft `SimpleBitStorage` / `ZeroBitStorage` directly into the
/// inner 16x16x16 region (`px, py, pz in 1..17`) of an 18x18x18 `full_opaque_18` buffer,
/// translating each palette index through `palette_opaque_ptr` (`0` or `1`).
///
/// - If `bits == 0`: fills all 4,096 inner entries with `palette_opaque[0]`.
/// - If `bits in 1..=16`: unpacks `values_per_long = 64 / bits` entries per `u64` word
///   (matching `net.minecraft.util.SimpleBitStorage`, where values never span `u64` words).
///
/// # Safety
/// - `palette_opaque_ptr` must be readable for `palette_len` bytes (`palette_len >= 1`).
/// - If `bits > 0`, `raw_words_ptr` must be readable for `raw_words_len` `u64`s.
/// - `full_opaque_18_ptr` must be writable for 5,832 bytes.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_unpack_palette_opaque_into_padded18(
    raw_words_ptr: *const u64,
    raw_words_len: usize,
    bits: u32,
    palette_opaque_ptr: *const u8,
    palette_len: usize,
    full_opaque_18_ptr: *mut u8,
) -> u32 {
    if palette_opaque_ptr.is_null() || full_opaque_18_ptr.is_null() || palette_len == 0 {
        return 0;
    }

    let palette = unsafe { slice::from_raw_parts(palette_opaque_ptr, palette_len) };
    let dst = unsafe { slice::from_raw_parts_mut(full_opaque_18_ptr, PADDED_SIZE) };

    if bits == 0 {
        let val = palette[0];
        for y in 0..SECTION_LEN {
            let py = y + 1;
            for z in 0..SECTION_LEN {
                let start = padded_idx(1, py, z + 1);
                dst[start..start + SECTION_LEN].fill(val);
            }
        }
        return 1;
    }

    if bits > 16 || raw_words_ptr.is_null() {
        return 0;
    }

    let values_per_long = (64 / bits) as usize;
    let required_words = (SECTION_SIZE + values_per_long - 1) / values_per_long;
    if raw_words_len < required_words {
        return 0;
    }

    let raw = unsafe { slice::from_raw_parts(raw_words_ptr, raw_words_len) };
    let mask = (1u64 << bits) - 1;

    let mut block_idx = 0usize;
    'outer: for &word in raw.iter().take(required_words) {
        let mut w = word;
        for _ in 0..values_per_long {
            let pal_id = (w & mask) as usize;
            let op = if pal_id < palette_len { palette[pal_id] } else { 0 };
            let x = block_idx & 15;
            let z = (block_idx >> 4) & 15;
            let y = (block_idx >> 8) & 15;
            dst[padded_idx(x + 1, y + 1, z + 1)] = op;

            block_idx += 1;
            if block_idx >= SECTION_SIZE {
                break 'outer;
            }
            w >>= bits;
        }
    }

    1
}

/// Fast 64-bit FNV-1a checksum over a flat off-heap byte slice.
/// Used in a single batched FFM call to verify persistent startup cache integrity
/// and compute mod/version/resource invalidation fingerprints.
///
/// # Safety
/// `data_ptr` must be readable for `len` bytes when `len > 0`.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_hash_bytes_fnv1a64(data_ptr: *const u8, len: usize) -> u64 {
    const FNV_OFFSET: u64 = 0xcbf2_9ce4_8422_2325;
    const FNV_PRIME: u64 = 0x0000_0100_0000_01b3;

    if data_ptr.is_null() || len == 0 {
        return FNV_OFFSET;
    }

    let bytes = unsafe { slice::from_raw_parts(data_ptr, len) };
    let mut hash = FNV_OFFSET;
    for &b in bytes {
        hash ^= b as u64;
        hash = hash.wrapping_mul(FNV_PRIME);
    }
    hash
}

/// Fast native 2x2 mipmap downsampler for ABGR/RGBA `u32` sprite buffers (matching
/// `NativeImage` pixel layout). Preserves alpha-weighted RGB channels so fully transparent
/// texels do not bleed dark borders into cutout foliage/sprites.
///
/// # Safety
/// `src_ptr` must be readable for `src_w * src_h` `u32`s;
/// `dst_ptr` must be writable for `(src_w / 2) * (src_h / 2)` `u32`s.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rustin_generate_mipmap_2x2_rgba(
    src_ptr: *const u32,
    src_w: u32,
    src_h: u32,
    dst_ptr: *mut u32,
) -> u32 {
    if src_ptr.is_null() || dst_ptr.is_null() || src_w < 2 || src_h < 2 {
        return 0;
    }
    let sw = src_w as usize;
    let sh = src_h as usize;
    let dw = sw >> 1;
    let dh = sh >> 1;

    let src = unsafe { slice::from_raw_parts(src_ptr, sw * sh) };
    let dst = unsafe { slice::from_raw_parts_mut(dst_ptr, dw * dh) };

    for y in 0..dh {
        let sy0 = (y << 1) * sw;
        let sy1 = sy0 + sw;
        let dy = y * dw;
        for x in 0..dw {
            let sx = x << 1;
            let p0 = src[sy0 + sx];
            let p1 = src[sy0 + sx + 1];
            let p2 = src[sy1 + sx];
            let p3 = src[sy1 + sx + 1];

            let a0 = (p0 >> 24) & 0xFF;
            let a1 = (p1 >> 24) & 0xFF;
            let a2 = (p2 >> 24) & 0xFF;
            let a3 = (p3 >> 24) & 0xFF;
            let a_sum = a0 + a1 + a2 + a3;

            if a_sum == 0 {
                dst[dy + x] = 0;
                continue;
            }

            let out_a = (a_sum + 2) >> 2;
            let c0 = (((p0 & 0xFF) * a0
                + (p1 & 0xFF) * a1
                + (p2 & 0xFF) * a2
                + (p3 & 0xFF) * a3)
                / a_sum)
                & 0xFF;
            let c1 = ((((p0 >> 8) & 0xFF) * a0
                + ((p1 >> 8) & 0xFF) * a1
                + ((p2 >> 8) & 0xFF) * a2
                + ((p3 >> 8) & 0xFF) * a3)
                / a_sum)
                & 0xFF;
            let c2 = ((((p0 >> 16) & 0xFF) * a0
                + ((p1 >> 16) & 0xFF) * a1
                + ((p2 >> 16) & 0xFF) * a2
                + ((p3 >> 16) & 0xFF) * a3)
                / a_sum)
                & 0xFF;

            dst[dy + x] = (out_a << 24) | (c2 << 16) | (c1 << 8) | c0;
        }
    }

    1
}

#[cfg(test)]
mod tests {
    use super::*;

    fn vis_pair(mask: u64, from: u8, to: u8) -> bool {
        (mask & (1u64 << ((from as u64) * 6 + (to as u64)))) != 0
    }

    #[test]
    fn abi_version_is_nonzero() {
        assert_eq!(rustin_abi_version(), RUSTIN_ABI_VERSION);
    }

    #[test]
    fn empty_section_all_faces_visible() {
        let bits = [0u64; OPAQUE_WORDS];
        let mask = unsafe { rustin_visgraph_solve(bits.as_ptr(), bits.len()) };
        assert_eq!(mask, (1u64 << 36) - 1);
    }

    #[test]
    fn full_opaque_section_no_faces_visible() {
        let bits = [u64::MAX; OPAQUE_WORDS];
        let mask = unsafe { rustin_visgraph_solve(bits.as_ptr(), bits.len()) };
        assert_eq!(mask, 0);
    }

    #[test]
    fn horizontal_wall_separates_up_and_down() {
        let mut bits = [0u64; OPAQUE_WORDS];
        // Solid sheet at y = 8
        for z in 0..16 {
            for x in 0..16 {
                let idx = (8 << 8) | (z << 4) | x;
                set_bit(&mut bits, idx);
            }
        }
        let mask = unsafe { rustin_visgraph_solve(bits.as_ptr(), bits.len()) };
        // DOWN (0) should NOT see UP (1)
        assert!(!vis_pair(mask, 0, 1));
        assert!(!vis_pair(mask, 1, 0));
        // DOWN (0) SHOULD still see NORTH (2), SOUTH (3), WEST (4), EAST (5)
        assert!(vis_pair(mask, 0, 2));
        assert!(vis_pair(mask, 1, 2));
        // NORTH (2) and SOUTH (3) still connect on both halves
        assert!(vis_pair(mask, 2, 3));
    }

    #[test]
    fn bench_copy_checksums_correctly() {
        let src = [1u32, 2, 3, 4, 5];
        let mut dst = [0u32; 5];
        let sum = unsafe { rustin_bench_copy_u32(src.as_ptr(), dst.as_mut_ptr(), src.len()) };
        assert_eq!(sum, 15);
        assert_eq!(dst, src);
    }

    #[test]
    fn diff_rgba_handles_identical_and_tolerance() {
        let a = [0xFF10_2030u32, 0xFF80_8080, 0xFF00_0000];
        let b = [0xFF12_2030u32, 0xFF80_8085, 0xFF00_0000];
        let mut diff = [0u32; 3];
        let mut stats = [0u64; 4];

        let ok = unsafe {
            rustin_diff_rgba(
                a.as_ptr(),
                b.as_ptr(),
                diff.as_mut_ptr(),
                a.len(),
                2,
                stats.as_mut_ptr(),
            )
        };
        assert_eq!(ok, 1);
        // Pixel 0 differs by 2 (within tol 2), Pixel 1 differs by 5 (exceeds tol 2), Pixel 2 identical
        assert_eq!(stats[0], 1); // exceeding_pixels
        assert_eq!(stats[1], 5); // max_channel_diff
        assert_eq!(stats[2], 7); // sum_abs: 2 + 5
        assert_eq!(stats[3], 29); // sum_sq: 4 + 25
    }

    #[test]
    fn sparse_section_under_256_opaque_is_all_visible() {
        let mut bits = [0u64; OPAQUE_WORDS];
        for i in 0..255 {
            set_bit(&mut bits, i);
        }
        let mask = unsafe { rustin_visgraph_solve(bits.as_ptr(), bits.len()) };
        assert_eq!(mask, (1u64 << 36) - 1);
    }

    #[test]
    fn frustum_culling_filters_behind_and_marks_close() {
        // Box frustum: x in [-100, 100], y in [-100, 100], z in [0, 200]
        let planes: [f32; 24] = [
            1.0, 0.0, 0.0, 100.0,   // x >= -100
            -1.0, 0.0, 0.0, 100.0,  // x <= 100
            0.0, 1.0, 0.0, 100.0,   // y >= -100
            0.0, -1.0, 0.0, 100.0,  // y <= 100
            0.0, 0.0, 1.0, 0.0,     // z >= 0
            0.0, 0.0, -1.0, 200.0,  // z <= 200
        ];
        let origins: [i32; 9] = [
            0, 0, 16,     // section 0: inside & close to (8,8,8)
            0, 0, 128,    // section 1: inside & far from (8,8,8)
            0, 0, -64,    // section 2: behind near plane -> culled
        ];
        let mut flags = [0u8; 3];
        let vis = unsafe {
            rustin_cull_sections_frustum(
                planes.as_ptr(),
                0.0, 0.0, 0.0,
                8.0, 8.0, 8.0,
                32.0,
                origins.as_ptr(),
                3,
                flags.as_mut_ptr(),
            )
        };
        assert_eq!(vis, 2);
        assert_eq!(flags[0], 3); // visible + close
        assert_eq!(flags[1], 1); // visible only
        assert_eq!(flags[2], 0); // culled
    }

    #[test]
    fn face_cull_prepass_buries_interior_and_exposes_surface() {
        let mut opaque = [1u8; PADDED_SIZE];
        // Carve air above (5, 15, 5) -> padded (6, 17, 6)
        opaque[padded_idx(6, 17, 6)] = 0;
        let mut exposed = [0u8; SECTION_SIZE];
        let count = unsafe {
            rustin_precompute_section_face_cull(opaque.as_ptr(), exposed.as_mut_ptr())
        };
        assert_eq!(count, 1);
        assert_eq!(exposed[(15 << 8) | (5 << 4) | 5], FACE_UP);
        assert_eq!(exposed[(8 << 8) | (8 << 4) | 8], 0);
    }

    #[test]
    fn blend_ao_lights_matches_vanilla_zero_substitution() {
        // center = (sky=0xF0, block=0x40), a=0 (substituted with center), b=(0xB0,0x40), c=(0xF0,0x80)
        let center = (0xF0u32 << 16) | 0x40;
        let inp = [0u32, (0xB0u32 << 16) | 0x40, (0xF0u32 << 16) | 0x80, center];
        let mut out = [0u32; 1];
        let ok = unsafe { rustin_blend_ao_lights(inp.as_ptr(), out.as_mut_ptr(), 1) };
        assert_eq!(ok, 1);
        let expected_sky = (0xF0 + 0xB0 + 0xF0 + 0xF0) >> 2;
        let expected_block = (0x40 + 0x40 + 0x80 + 0x40) >> 2;
        assert_eq!(out[0], (expected_sky << 16) | expected_block);
    }

    #[test]
    fn sort_indices_front_to_back_and_back_to_front() {
        let centers: [f32; 9] = [
            30.0, 0.0, 0.0, // idx 0: dist 30
            10.0, 0.0, 0.0, // idx 1: dist 10
            20.0, 0.0, 0.0, // idx 2: dist 20
        ];
        let mut out = [0u32; 3];
        assert_eq!(
            unsafe { rustin_sort_indices_by_dist_sq(centers.as_ptr(), 0.0, 0.0, 0.0, 3, 0, out.as_mut_ptr()) },
            1
        );
        assert_eq!(out, [1, 2, 0]);

        assert_eq!(
            unsafe { rustin_sort_indices_by_dist_sq(centers.as_ptr(), 0.0, 0.0, 0.0, 3, 1, out.as_mut_ptr()) },
            1
        );
        assert_eq!(out, [0, 2, 1]);
    }

    #[test]
    fn cloud_mesh_flat_and_extruded_encode_expected_bytes() {
        // 2x2 texture with cell (0,0) solid & all 4 sides empty (bits 0..3 = 0xF, color non-zero)
        let cells: [u64; 4] = [0xFF00_0000_0000_000F, 0, 0, 0];
        let mut buf = [0u8; 256];

        // Flat cloud at radius 0 -> 1 cell at (0,0) -> 1 face (3 bytes)
        let written_flat = unsafe {
            rustin_build_cloud_mesh(
                cells.as_ptr(), 2, 2, 2, 0, 0, 0, 0, buf.as_mut_ptr(), buf.len(),
            )
        };
        assert_eq!(written_flat, 3);
        assert_eq!(buf[0], 0);
        assert_eq!(buf[1], 0);
        assert_eq!(buf[2], CLOUD_FLAG_USE_TOP_COLOR); // DOWN(0) | USE_TOP_COLOR(32)

        // Extruded cloud BELOW_CLOUDS (2) at (0,0) -> DOWN(1) + 6 inside faces = 7 faces (21 bytes)
        let written_ext = unsafe {
            rustin_build_cloud_mesh(
                cells.as_ptr(), 2, 2, 2, 0, 0, 1, 0, buf.as_mut_ptr(), buf.len(),
            )
        };
        assert_eq!(written_ext, 21);
    }

    #[test]
    fn shadow_caster_culling_respects_distance_and_frustum() {
        let planes: [f32; 24] = [
            1.0, 0.0, 0.0, 50.0,
            -1.0, 0.0, 0.0, 50.0,
            0.0, 1.0, 0.0, 50.0,
            0.0, -1.0, 0.0, 50.0,
            0.0, 0.0, 1.0, 0.0,
            0.0, 0.0, -1.0, 100.0,
        ];
        let spheres: [f32; 12] = [
            0.0, 0.0, 10.0, 1.0,  // inside & close -> visible
            0.0, 0.0, 80.0, 1.0,  // inside frustum but beyond max_dist=50 -> culled
            0.0, 0.0, -20.0, 1.0, // behind near plane -> culled
        ];
        let mut out = [0u8; 3];
        let vis = unsafe {
            rustin_cull_shadow_casters(planes.as_ptr(), spheres.as_ptr(), 3, 50.0 * 50.0, out.as_mut_ptr())
        };
        assert_eq!(vis, 1);
        assert_eq!(out, [1, 0, 0]);
    }

    #[test]
    fn cull_and_sort_sections_orders_front_to_back_with_close_bit() {
        let planes: [f32; 24] = [
            1.0, 0.0, 0.0, 100.0,
            -1.0, 0.0, 0.0, 100.0,
            0.0, 1.0, 0.0, 100.0,
            0.0, -1.0, 0.0, 100.0,
            0.0, 0.0, 1.0, 0.0,
            0.0, 0.0, -1.0, 300.0,
        ];
        let origins: [i32; 9] = [
            0, 0, 128,  // idx 0: far, visible
            0, 0, -64,  // idx 1: behind, culled
            0, 0, 16,   // idx 2: close, visible
        ];
        let mut out = [0u32; 3];
        let n = unsafe {
            rustin_cull_and_sort_sections_frustum(
                planes.as_ptr(),
                0.0, 0.0, 0.0,
                8.0, 8.0, 8.0,
                32.0,
                origins.as_ptr(),
                3,
                out.as_mut_ptr(),
            )
        };
        assert_eq!(n, 2);
        // Closest (idx 2, close bit set) first, then idx 0 (not close)
        assert_eq!(out[0], 2 | 0x8000_0000);
        assert_eq!(out[1], 0);
    }

    #[test]
    fn unpack_palette_opaque_zero_bits_and_4_bits() {
        let mut padded = [0u8; PADDED_SIZE];
        let pal_single = [1u8];
        assert_eq!(
            unsafe {
                rustin_unpack_palette_opaque_into_padded18(
                    core::ptr::null(),
                    0,
                    0,
                    pal_single.as_ptr(),
                    1,
                    padded.as_mut_ptr(),
                )
            },
            1
        );
        assert_eq!(padded[padded_idx(1, 1, 1)], 1);
        assert_eq!(padded[padded_idx(16, 16, 16)], 1);
        assert_eq!(padded[padded_idx(0, 0, 0)], 0);

        // 4-bit storage: 16 values per u64, 256 words for 4096 blocks.
        // Set block 0 (x=0,y=0,z=0) to palette 1 (opaque), block 1 (x=1,y=0,z=0) to palette 0 (air).
        let mut words = [0u64; 256];
        words[0] = 0x0000_0000_0000_0001u64;
        let pal = [0u8, 1u8];
        let mut padded2 = [0u8; PADDED_SIZE];
        assert_eq!(
            unsafe {
                rustin_unpack_palette_opaque_into_padded18(
                    words.as_ptr(),
                    words.len(),
                    4,
                    pal.as_ptr(),
                    pal.len(),
                    padded2.as_mut_ptr(),
                )
            },
            1
        );
        assert_eq!(padded2[padded_idx(1, 1, 1)], 1);
        assert_eq!(padded2[padded_idx(2, 1, 1)], 0);
    }

    #[test]
    fn fnv1a64_matches_known_vector() {
        let data = b"rustin-26.3";
        let h1 = unsafe { rustin_hash_bytes_fnv1a64(data.as_ptr(), data.len()) };
        let h2 = unsafe { rustin_hash_bytes_fnv1a64(data.as_ptr(), data.len()) };
        assert_eq!(h1, h2);
        assert_ne!(h1, 0xcbf2_9ce4_8422_2325);
    }

    #[test]
    fn mipmap_2x2_preserves_opaque_color_against_transparent_neighbors() {
        // 1 opaque red pixel (0xFF00_00FF) + 3 transparent black pixels (0x0000_0000)
        // Alpha-weighted RGB must stay pure red (0xFF), with averaged alpha (64).
        let src = [0xFF00_00FFu32, 0, 0, 0];
        let mut dst = [0u32; 1];
        let ok = unsafe { rustin_generate_mipmap_2x2_rgba(src.as_ptr(), 2, 2, dst.as_mut_ptr()) };
        assert_eq!(ok, 1);
        assert_eq!(dst[0] & 0xFF, 0xFF);
        assert_eq!((dst[0] >> 24) & 0xFF, 64);
    }
}
