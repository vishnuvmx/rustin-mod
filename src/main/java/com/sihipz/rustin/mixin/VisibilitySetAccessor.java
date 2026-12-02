package com.sihipz.rustin.mixin;

import net.minecraft.client.renderer.chunk.VisibilitySet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.BitSet;

@Mixin(VisibilitySet.class)
public interface VisibilitySetAccessor {
	@Accessor("data")
	BitSet rustin$getData();
}
