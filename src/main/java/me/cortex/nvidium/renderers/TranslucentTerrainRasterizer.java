package me.cortex.nvidium.renderers;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import me.cortex.nvidium.mixin.minecraft.FrontendRenderPassAccessor;
import me.cortex.nvidium.vk.buffers.VkDeviceOnlyMappedBuffer;
import me.cortex.nvidium.vk.shader.VkPipeline;
import me.cortex.nvidium.vk.shader.VkPipelineLayout;
import me.cortex.nvidium.vk.shader.VkShaderType;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.KHRPushDescriptor;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;

import static org.lwjgl.vulkan.EXTMeshShader.vkCmdDrawMeshTasksIndirectEXT;
import static org.lwjgl.vulkan.VK10.*;

public class TranslucentTerrainRasterizer extends Phase {
    private final VkPipeline shader;
    private final VkPipeline[] oitShaders;

    public TranslucentTerrainRasterizer(VkPipelineLayout layout) {
        shader = VkPipeline.make()
                .addSource(VkShaderType.TASK, Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/task.glsl"))
                .addSource(VkShaderType.MESH, Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/mesh.glsl"))
                .nextSourceShaderDefines(ShaderDefines.builder().define("TRANSLUCENT_PASS"))
                .addSource(VkShaderType.FRAGMENT, Identifier.fromNamespaceAndPath("nvidium", "terrain/frag.frag"))
                .withLayout(layout)
                .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 0xFFFFFFFF))
                .withDepthTest(true)
                .withDepthWrite(true)
                .compile();

        oitShaders = new VkPipeline[]{
                VkPipeline.make()
                        .addSource(VkShaderType.TASK, Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/task.glsl"))
                        .addSource(VkShaderType.MESH, Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/mesh.glsl"))
                        .nextSourceShaderDefines(ShaderDefines.builder()
                                .define("TRANSLUCENT_PASS")
                                .define("ALPHA_CUTOUT", 0.01f)
                                .define("OIT")
                                .define("OIT_WAVELET_RANK", 2)
                                .define("OIT_COEFF_COUNT", LevelRenderer.OIT_COEFFICIENT_COUNT)
                                .define("OIT_COEFF_ATTACHMENT_COUNT", LevelRenderer.OIT_TRANSMITTANCE_TARGET_COUNT)
                                .define("OIT_ALPHA_ONLY")
                                .define("OIT_DEPTH_BOUNDS")
                        )
                        .addSource(VkShaderType.FRAGMENT, Identifier.fromNamespaceAndPath("nvidium", "terrain/frag.frag"))
                        .withLayout(layout)
                        .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.MAX), GpuFormat.RGBA32_FLOAT, 15))
                        .withDepthTest(true)
                        .withDepthWrite(false)
                        .compile(),

                VkPipeline.make()
                        .addSource(VkShaderType.TASK, Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/task.glsl"))
                        .addSource(VkShaderType.MESH, Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/mesh.glsl"))
                        .nextSourceShaderDefines(ShaderDefines.builder()
                                .define("TRANSLUCENT_PASS")
                                .define("ALPHA_CUTOUT", 0.01f)
                                .define("OIT")
                                .define("OIT_WAVELET_RANK", 2)
                                .define("OIT_COEFF_COUNT", LevelRenderer.OIT_COEFFICIENT_COUNT)
                                .define("OIT_COEFF_ATTACHMENT_COUNT", LevelRenderer.OIT_TRANSMITTANCE_TARGET_COUNT)
                                .define("OIT_ALPHA_ONLY")
                                .define("OIT_TRANSMITTANCE")
                        )
                        .addSource(VkShaderType.FRAGMENT, Identifier.fromNamespaceAndPath("nvidium", "terrain/frag.frag"))
                        .withLayout(layout)
                        .withColorTargetStates(
                                Collections.nCopies(LevelRenderer.OIT_TRANSMITTANCE_TARGET_COUNT, new ColorTargetState(Optional.of(BlendFunction.ADDITIVE), GpuFormat.RGBA16_FLOAT, 15))
                                        .toArray(ColorTargetState[]::new)
                        )
                        .withDepthTest(true)
                        .withDepthWrite(false)
                        .compile(),

                VkPipeline.make()
                        .addSource(VkShaderType.TASK, Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/task.glsl"))
                        .addSource(VkShaderType.MESH, Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/mesh.glsl"))
                        .nextSourceShaderDefines(ShaderDefines.builder()
                                .define("TRANSLUCENT_PASS")
                                .define("ALPHA_CUTOUT", 0.01f)
                                .define("OIT")
                                .define("OIT_WAVELET_RANK", 2)
                                .define("OIT_COEFF_COUNT", LevelRenderer.OIT_COEFFICIENT_COUNT)
                                .define("OIT_COEFF_ATTACHMENT_COUNT", LevelRenderer.OIT_TRANSMITTANCE_TARGET_COUNT)
                                .define("OIT_ACCUMULATE")
                        )
                        .addSource(VkShaderType.FRAGMENT, Identifier.fromNamespaceAndPath("nvidium", "terrain/frag.frag"))
                        .withLayout(layout)
                        .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.ADDITIVE), GpuFormat.RGBA16_FLOAT, 15))
                        .withDepthTest(true)
                        .withDepthWrite(false)
                        .compile(),
        };
    }

    private void bindRPTextureViewAndSampler(VkCommandBuffer commandBuffer, VkPipelineLayout layout, FrontendRenderPass renderPass, String []names, int baseBindingPoint) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(names.length, stack);
            for (int i = 0; i < names.length; i++) {
                TextureViewAndSampler texViewAndSampler = (TextureViewAndSampler)((FrontendRenderPassAccessor)renderPass)
                        .nvidium$getUniforms().get(names[i]);

                VkDescriptorImageInfo.Buffer descInfo = VkDescriptorImageInfo.calloc(1, stack)
                        .sampler(((VulkanGpuSampler)texViewAndSampler.sampler()).vkSampler())
                        .imageView(((VulkanGpuTextureView)texViewAndSampler.view()).vkImageView())
                        .imageLayout(VK_IMAGE_LAYOUT_GENERAL);

                writes.get(i)
                        .sType$Default()
                        .dstBinding(i + baseBindingPoint)
                        .dstArrayElement(0)
                        .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                        .descriptorCount(1)
                        .pImageInfo(descInfo);
            }

            KHRPushDescriptor.vkCmdPushDescriptorSetKHR(
                    commandBuffer,
                    VK_PIPELINE_BIND_POINT_GRAPHICS,
                    layout.layout(),
                    0,
                    writes
            );
        }
    }

    public void raster(CommandEncoder commandEncoder, VkCommandBuffer commandBuffer, VkPipelineLayout layout, TerrainRenderPass pass, FrontendRenderPass renderPass, int regionCount, VkDeviceOnlyMappedBuffer mdiCommandBuffer, GpuSampler terrainSampler, OitStage stage) {
        shader.bind(commandBuffer);
        PrimaryTerrainRasterizer.bindTextures(commandBuffer, layout, pass, terrainSampler);

        timing.begin(commandEncoder);
        if (stage == null) {
            vkCmdDrawMeshTasksIndirectEXT(commandBuffer, mdiCommandBuffer.getHandle(), 0, regionCount, 16);
        } else {
            switch (stage) {
                case OitStage.DEPTH_BOUNDS:
                    oitShaders[0].bind(commandBuffer);
                    break;
                case OitStage.TRANSMITTANCE:
                    bindRPTextureViewAndSampler(commandBuffer, layout, renderPass, new String[]{"DepthBoundsSampler"}, 3);
                    oitShaders[1].bind(commandBuffer);
                    break;
                case OitStage.ACCUMULATE:
                    bindRPTextureViewAndSampler(commandBuffer, layout, renderPass, new String[]{"DepthBoundsSampler", "Coeff0", "Coeff1"}, 3);
                    oitShaders[2].bind(commandBuffer);
                    break;
            }
            vkCmdDrawMeshTasksIndirectEXT(commandBuffer, mdiCommandBuffer.getHandle(), 0, regionCount, 16);
        }
        timing.end(commandEncoder);
    }

    public void delete() {
        timing.free();
        shader.delete();
        for (var s : oitShaders) {
            s.delete();
        }
    }
}
