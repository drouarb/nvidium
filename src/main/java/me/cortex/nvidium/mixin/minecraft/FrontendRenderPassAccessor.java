package me.cortex.nvidium.mixin.minecraft;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.HashMap;
import java.util.List;
import java.util.Optional;

@Mixin(FrontendRenderPass.class)
public interface FrontendRenderPassAccessor {
    @Accessor("renderArea")
    RenderPass.RenderArea nvidium$getRenderArea();

    @Accessor("colorAttachments")
    List<RenderPassDescriptor.Attachment<Optional<Vector4fc>>> nvidium$getColorAttachments();

    @Accessor("hasDepthAttachment")
    boolean nvidium$hasDepthAttachment();

    @Accessor("uniforms")
    HashMap<String, Object> nvidium$getUniforms();
}
