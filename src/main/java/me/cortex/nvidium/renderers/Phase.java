package me.cortex.nvidium.renderers;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.GlSampler;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import me.cortex.nvidium.Nvidium;
import me.cortex.nvidium.mixin.minecraft.FrontendGpuDeviceAccessor;
import me.cortex.nvidium.mixin.minecraft.FrontendRenderPassAccessor;
import me.cortex.nvidium.util.GPUTiming;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.*;

public abstract class Phase {
    GPUTiming timing = new GPUTiming();

    public void delete() {
        timing.free();
    }

    public GPUTiming getTiming() {
        return timing;
    }

    public static void setTexture(GpuTextureView texView, int bindingPoint, GpuSampler sampler) {
        GlStateManager state = ((GlDevice) ((FrontendGpuDeviceAccessor) RenderSystem.getDevice()).nvidium$getBackend()).stateManager();

        GlTexture tex = (GlTexture) texView.texture();
        state._activeTexture(GL32C.GL_TEXTURE0 + bindingPoint);
        state._bindTexture(tex.glId());
        GL33C.glTexParameteri(GL32C.GL_TEXTURE_2D, GL32C.GL_TEXTURE_BASE_LEVEL, texView.baseMipLevel());
        GL33C.glTexParameteri(GL32C.GL_TEXTURE_2D, GL32C.GL_TEXTURE_MAX_LEVEL, texView.baseMipLevel() + texView.mipLevels() - 1);
        GL33C.glBindSampler(bindingPoint, sampler != null ? ((GlSampler) sampler).getId() : 0);
    }

    static void linkRenderpearlUniform(FrontendRenderPass renderPass, int programId, String name, int bindingPoint) {
        var wrap = ((FrontendRenderPassAccessor) renderPass).nvidium$getUniforms().get(name);
        if (wrap instanceof TextureViewAndSampler textureViewAndSampler) {
            setTexture(textureViewAndSampler.view(), bindingPoint, textureViewAndSampler.sampler());
        } else {
            setTexture((GpuTextureView) wrap, bindingPoint, null);
        }

        int location = GL20C.glGetUniformLocation(programId, name);
        GL41C.glProgramUniform1i(programId, location, bindingPoint);
    }

    public static void bindFogSamplers(FrontendRenderPass renderPass, int programId) {
        if (Nvidium.config.render_fog && Minecraft.getInstance().options.improvedFog().get()) {
            linkRenderpearlUniform(renderPass, programId, "SkySampler", 7);

            if (Minecraft.getInstance().gameRenderer.useImprovedTransparency()) {
                linkRenderpearlUniform(renderPass, programId, "CloudsSampler", 8);
                linkRenderpearlUniform(renderPass, programId, "CloudsDepthSampler", 9);
            }
        }
    }
}
