package me.cortex.nvidium.renderers;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import me.cortex.nvidium.vk.shader.VkPipeline;
import me.cortex.nvidium.vk.shader.VkPipelineLayout;
import me.cortex.nvidium.vk.shader.VkShaderType;
import net.minecraft.resources.Identifier;
import org.lwjgl.vulkan.VkCommandBuffer;

import java.util.Optional;

import static org.lwjgl.vulkan.EXTMeshShader.vkCmdDrawMeshTasksEXT;

public class SectionRasterizer extends Phase {

    private final VkPipeline shader;

    public SectionRasterizer(int debug, boolean writeDepth, VkPipelineLayout layout) {
        shader = VkPipeline.make()
                .addSource(VkShaderType.TASK, Identifier.fromNamespaceAndPath("nvidium", "occlusion/section_raster/task.glsl"))
                .addSource(VkShaderType.MESH, Identifier.fromNamespaceAndPath("nvidium", "occlusion/section_raster/mesh.glsl"))
                .addSource(VkShaderType.FRAGMENT, Identifier.fromNamespaceAndPath("nvidium", "occlusion/section_raster/fragment.glsl"))
                .withLayout(layout)
                .withColorTargetState(debug == 2 ? ColorTargetState.DEFAULT :
                        new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_NONE)
                )
                .withDepthTest(true)
                .withDepthWrite(debug == 2 && writeDepth)
                .withRepresentativeFragmentTest(debug == 0)
                .compile();
    }

    public void raster(CommandEncoder commandEncoder, VkCommandBuffer commandBuffer, int regionCount) {
        shader.bind(commandBuffer);
        timing.begin(commandEncoder);
        vkCmdDrawMeshTasksEXT(commandBuffer, regionCount, 1, 1);
        timing.end(commandEncoder);
    }

    public void delete() {
        timing.free();
        shader.delete();
    }
}
