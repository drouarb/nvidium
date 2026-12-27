package me.cortex.nvidium.vk.shader;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.backend.vulkan.VulkanConst;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import me.cortex.nvidium.Nvidium;
import me.cortex.nvidium.mixin.minecraft.FrontendGpuDeviceAccessor;
import me.cortex.nvidium.sodiumCompat.ShaderLoader;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.util.spvc.Spvc;
import org.lwjgl.util.spvc.SpvcReflectedResource;
import org.lwjgl.vulkan.*;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.lwjgl.util.spvc.Spv.SpvDecorationBinding;
import static org.lwjgl.vulkan.VK10.*;

public class VkPipeline {
    private final long pipeline;
    private final long[] shaderModules;
    private final long pipelineLayout;
    private final int bindPoint;

    private static final Map<String, Integer> bindingMap = Map.of(
            "DepthBoundsSampler", 3,
            "Coeff0", 4,
            "Coeff1", 5
    );

    private VkPipeline(long pipeline, long[] shaderModules, long pipelineLayout, int bindPoint) {
        this.pipeline = pipeline;
        this.shaderModules = shaderModules;
        this.pipelineLayout = pipelineLayout;
        this.bindPoint = bindPoint;
    }

    public long handle() {
        return pipeline;
    }

    public long layout() {
        return this.pipelineLayout;
    }

    public void bind(VkCommandBuffer commandBuffer) {
        VK12.vkCmdBindPipeline(commandBuffer, bindPoint, pipeline);
    }

    public void delete() {
        VkDevice vkDevice = ((VulkanDevice) ((FrontendGpuDeviceAccessor) RenderSystem.getDevice()).nvidium$getGpuDeviceBackend()).vkDevice();

        vkDestroyPipeline(vkDevice, pipeline, null);
        for (long shaderModule : shaderModules) {
            vkDestroyShaderModule(vkDevice, shaderModule, null);
        }
    }


    public static Builder make() {
        return new Builder();
    }

    public static class Builder {
        private final List<ShaderStage> sources = new ArrayList<>();
        private ColorTargetState[] colorTargetStates;
        private VkPipelineLayout layout = null;
        private boolean representativeFragmentTest = false;
        private boolean depthTest = false;
        private boolean depthWrite = false;
        private ShaderDefines.Builder shaderDefinesBuilder = ShaderDefines.builder();

        private Builder() {
        }

        public Builder addSource(VkShaderType type, Identifier path) {
            sources.add(new ShaderStage(type, path, ShaderLoader.parse(path, shaderDefinesBuilder)));
            shaderDefinesBuilder = ShaderDefines.builder();
            return this;
        }

        public Builder withDepthTest(boolean v) {
            this.depthTest = v;
            return this;
        }

        public Builder withDepthWrite(boolean v) {
            this.depthWrite = v;
            return this;
        }

        public Builder withColorTargetState(ColorTargetState colorTargetState) {
            this.colorTargetStates = new ColorTargetState[]{colorTargetState};
            return this;
        }

        public Builder withColorTargetStates(ColorTargetState[] colorTargetStates) {
            this.colorTargetStates = colorTargetStates;
            return this;
        }

        public Builder withLayout(VkPipelineLayout layout) {
            this.layout = layout;
            return this;
        }

        public Builder withRepresentativeFragmentTest(boolean v) {
            representativeFragmentTest = v;
            return this;
        }

        public Builder nextSourceShaderDefines(ShaderDefines.Builder builder) {
            this.shaderDefinesBuilder = builder;
            return this;
        }

        public VkPipeline compile() {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkDevice vkDevice = ((VulkanDevice) ((FrontendGpuDeviceAccessor) RenderSystem.getDevice()).nvidium$getGpuDeviceBackend()).vkDevice();

                VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(sources.size(), stack);

                GlslCompiler compiler = new GlslCompiler();
                long[] shaderModules = sources
                        .stream()
                        .mapToLong(stage -> createShaderModule(vkDevice, compiler, stage))
                        .toArray();
                compiler.close();

                for (int i = 0; i < sources.size(); i++) {
                    stages.get(i)
                            .sType$Default()
                            .stage(sources.get(i).type.vkFlag)
                            .module(shaderModules[i])
                            .pName(stack.UTF8("main"));
                }

                VkPipelineViewportStateCreateInfo viewportState = VkPipelineViewportStateCreateInfo.calloc(stack)
                        .sType$Default()
                        .viewportCount(1)
                        .scissorCount(1);

                VkPipelineDynamicStateCreateInfo dynamicState = VkPipelineDynamicStateCreateInfo.calloc(stack)
                        .sType$Default()
                        .pDynamicStates(stack.ints(
                                VK_DYNAMIC_STATE_VIEWPORT,
                                VK_DYNAMIC_STATE_SCISSOR
                        ));


                VkPipelineRasterizationStateCreateInfo rasterizationState = VkPipelineRasterizationStateCreateInfo.calloc(stack)
                        .sType$Default()
                        .depthClampEnable(false)
                        .rasterizerDiscardEnable(false)
                        .polygonMode(VK_POLYGON_MODE_FILL)
                        .cullMode(VK_CULL_MODE_BACK_BIT)
                        .frontFace(VK_FRONT_FACE_CLOCKWISE)
                        .depthBiasEnable(false)
                        .lineWidth(1.0f);

                VkPipelineMultisampleStateCreateInfo multisampleState = VkPipelineMultisampleStateCreateInfo.calloc(stack)
                        .sType$Default()
                        .rasterizationSamples(VK_SAMPLE_COUNT_1_BIT)
                        .sampleShadingEnable(false);

                VkPipelineColorBlendAttachmentState.Buffer colorBlendAttachment = VkPipelineColorBlendAttachmentState.calloc(colorTargetStates.length, stack);
                for (int i = 0; i < colorTargetStates.length; i++) {
                    VkPipelineColorBlendAttachmentState attachment = colorBlendAttachment.get(i)
                            .colorWriteMask(VulkanConst.toVk(colorTargetStates[i]));

                    colorTargetStates[i].blendFunction().ifPresentOrElse(
                            blend ->
                                    attachment
                                            .blendEnable(true)
                                            .colorBlendOp(VulkanConst.toVk(blend.color().op()))
                                            .alphaBlendOp(VulkanConst.toVk(blend.alpha().op()))
                                            .srcColorBlendFactor(VulkanConst.toVk(blend.color().sourceFactor()))
                                            .dstColorBlendFactor(VulkanConst.toVk(blend.color().destFactor()))
                                            .srcAlphaBlendFactor(VulkanConst.toVk(blend.alpha().sourceFactor()))
                                            .dstAlphaBlendFactor(VulkanConst.toVk(blend.alpha().destFactor())),
                            () -> attachment
                                    .blendEnable(false)
                    );
                }


                VkPipelineColorBlendStateCreateInfo colorBlendState = VkPipelineColorBlendStateCreateInfo.calloc(stack)
                        .sType$Default()
                        .logicOpEnable(false)
                        .pAttachments(colorBlendAttachment);

                VkPipelineDepthStencilStateCreateInfo depthStencilState = VkPipelineDepthStencilStateCreateInfo.calloc(stack)
                        .sType$Default()
                        .depthTestEnable(this.depthTest)
                        .depthWriteEnable(this.depthWrite)
                        .depthCompareOp(VK_COMPARE_OP_GREATER_OR_EQUAL)
                        .depthBoundsTestEnable(false)
                        .stencilTestEnable(false);

                VkPipelineRenderingCreateInfoKHR renderingInfo = VkPipelineRenderingCreateInfoKHR.calloc(stack)
                        .sType$Default()
                        .depthAttachmentFormat(VK_FORMAT_D32_SFLOAT)
                        .stencilAttachmentFormat(VK_FORMAT_UNDEFINED);

                if (colorTargetStates.length > 0) {
                    IntBuffer colorFormats = stack.mallocInt(colorTargetStates.length);
                    for (int i = 0; i < colorTargetStates.length; i++) {
                        colorFormats.put(i, VulkanConst.toVk(colorTargetStates[i].format()));
                    }

                    renderingInfo.pColorAttachmentFormats(colorFormats);
                    renderingInfo.colorAttachmentCount(colorTargetStates.length);
                } else {
                    renderingInfo.colorAttachmentCount(0);
                }

                VkGraphicsPipelineCreateInfo.Buffer pipelineInfo = VkGraphicsPipelineCreateInfo.calloc(1, stack)
                        .sType$Default();
                pipelineInfo.get(0)
                        .pStages(stages)
                        .layout(layout.layout())
                        .pViewportState(viewportState)
                        .pDynamicState(dynamicState)
                        .pRasterizationState(rasterizationState)
                        .pMultisampleState(multisampleState)
                        .pColorBlendState(colorBlendState)
                        .pDepthStencilState(depthStencilState)
                        .pNext(renderingInfo);

                if (Nvidium.SUPPORT_NV_representative_fragment_test && this.representativeFragmentTest) {
                    VkPipelineRepresentativeFragmentTestStateCreateInfoNV representativeState = VkPipelineRepresentativeFragmentTestStateCreateInfoNV.calloc(stack)
                            .sType$Default()
                            .representativeFragmentTestEnable(true);

                    renderingInfo.pNext(representativeState.address());
                }

                LongBuffer pPipeline = stack.mallocLong(1);

                int result = vkCreateGraphicsPipelines(
                        vkDevice,
                        VK_NULL_HANDLE,
                        pipelineInfo,
                        null,
                        pPipeline
                );

                if (result != VK_SUCCESS) {
                    throw new RuntimeException("Failed to create graphics pipeline: " + result);
                }

                long pipeline = pPipeline.get(0);

                return new VkPipeline(pipeline, shaderModules, layout.layout(), VK_PIPELINE_BIND_POINT_GRAPHICS);
            }
        }

        public VkPipeline compileCompute() {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkDevice vkDevice = ((VulkanDevice) ((FrontendGpuDeviceAccessor) RenderSystem.getDevice()).nvidium$getGpuDeviceBackend()).vkDevice();

                GlslCompiler compiler = new GlslCompiler();
                long[] shaderModules = sources
                        .stream()
                        .mapToLong(stage -> createShaderModule(vkDevice, compiler, stage))
                        .toArray();
                compiler.close();

                VkPipelineShaderStageCreateInfo stage = VkPipelineShaderStageCreateInfo.calloc(stack)
                        .sType$Default()
                        .stage(VK_SHADER_STAGE_COMPUTE_BIT)
                        .module(shaderModules[0])
                        .pName(stack.UTF8("main"));

                VkComputePipelineCreateInfo.Buffer pipelineInfo = VkComputePipelineCreateInfo.calloc(1, stack)
                        .sType$Default()
                        .stage(stage)
                        .layout(layout.layout());

                LongBuffer pPipeline = stack.mallocLong(1);

                int result = vkCreateComputePipelines(
                        vkDevice,
                        VK_NULL_HANDLE,
                        pipelineInfo,
                        null,
                        pPipeline
                );

                if (result != VK_SUCCESS) {
                    throw new RuntimeException("Failed to create compute pipeline: " + result);
                }

                long pipeline = pPipeline.get(0);

                return new VkPipeline(pipeline, shaderModules, layout.layout(), VK_PIPELINE_BIND_POINT_COMPUTE);
            }
        }

        private static long createShaderModule(VkDevice device, GlslCompiler compiler, ShaderStage stage) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                ByteBuffer spirv = compiler.compileGlsl(stack, stage);

                VkShaderModuleCreateInfo createInfo = VkShaderModuleCreateInfo.calloc(stack)
                        .sType$Default()
                        .pCode(spirv);

                LongBuffer pShaderModule = stack.mallocLong(1);
                int result = vkCreateShaderModule(device, createInfo, null, pShaderModule);

                if (result != VK_SUCCESS) {
                    throw new RuntimeException("Failed to create shader module: " + result);
                }

                return pShaderModule.get(0);
            }
        }
    }

    private static class GlslCompiler {
        long spvcContext;
        private final long shaderCompiler = Shaderc.shaderc_compiler_initialize();
        private final long shaderOptions = Shaderc.shaderc_compile_options_initialize();

        public GlslCompiler() {
            if (shaderCompiler == MemoryUtil.NULL || shaderOptions == MemoryUtil.NULL) {
                throw new IllegalStateException("Failed to initialize Shaderc");
            }

            Shaderc.shaderc_compile_options_set_source_language(shaderOptions, Shaderc.shaderc_source_language_glsl);
            Shaderc.shaderc_compile_options_set_target_env(shaderOptions, Shaderc.shaderc_target_env_vulkan, Shaderc.shaderc_env_version_vulkan_1_2);
            Shaderc.shaderc_compile_options_set_generate_debug_info(shaderOptions);
            Shaderc.shaderc_compile_options_set_optimization_level(shaderOptions, Shaderc.shaderc_optimization_level_performance);
            Shaderc.shaderc_compile_options_set_auto_bind_uniforms(shaderOptions, true);

            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer ptr = stack.mallocPointer(1);

                if (Spvc.spvc_context_create(ptr) != Spvc.SPVC_SUCCESS) {
                    throw new IllegalStateException("Failed to initialize Spvc");
                }

                spvcContext = ptr.get(0);
            }
        }

        public ByteBuffer compileGlsl(MemoryStack stack, ShaderStage stage) {
            System.out.println("Compiling " + stage.path);
            long result = Shaderc.shaderc_compile_into_spv(
                    shaderCompiler,
                    stage.source,
                    stage.type.shadercType,
                    stage.path.toString(),
                    "main",
                    shaderOptions
            );
            if (result == MemoryUtil.NULL) {
                throw new IllegalStateException("Shaderc returned NULL while compiling " + stage.path);
            }

            int status = Shaderc.shaderc_result_get_compilation_status(result);
            if (status != Shaderc.shaderc_compilation_status_success) {
                System.out.println(stage.source);
                String error = Shaderc.shaderc_result_get_error_message(result);

                throw new IllegalArgumentException("Failed to compile " + stage.path + ":\n" + error);
            }

            ByteBuffer shadercBytes = Shaderc.shaderc_result_get_bytes(result);
            if (shadercBytes == null) {
                throw new IllegalStateException("Shaderc returned no SPIR-V bytes for " + stage.path.getPath());
            }

            ByteBuffer spirv = stack.malloc(shadercBytes.remaining());
            spirv.put(shadercBytes);
            spirv.flip();

            Shaderc.shaderc_result_release(result);

            injectBindings(spirv.asIntBuffer());

            return spirv;
        }

        private void injectBindings(IntBuffer spirv) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer ptr = stack.mallocPointer(1);

                int result = Spvc.spvc_context_parse_spirv(spvcContext, spirv, spirv.remaining(), ptr);
                if (result != Spvc.SPVC_SUCCESS)
                    throw new IllegalStateException(Spvc.spvc_context_get_last_error_string(spvcContext));

                long ir = ptr.get(0);
                result = Spvc.spvc_context_create_compiler(spvcContext, Spvc.SPVC_BACKEND_NONE, ir,
                        Spvc.SPVC_CAPTURE_MODE_TAKE_OWNERSHIP, ptr);
                if (result != Spvc.SPVC_SUCCESS)
                    throw new IllegalStateException(Spvc.spvc_context_get_last_error_string(spvcContext));

                long compiler = ptr.get(0);
                result = Spvc.spvc_compiler_create_shader_resources(compiler, ptr);
                if (result != Spvc.SPVC_SUCCESS)
                    throw new IllegalStateException(Spvc.spvc_context_get_last_error_string(spvcContext));

                long resources = ptr.get(0);
                PointerBuffer count = stack.mallocPointer(1);
                IntBuffer offset = stack.mallocInt(1);

                result = Spvc.spvc_resources_get_resource_list_for_type(
                        resources, Spvc.SPVC_RESOURCE_TYPE_SAMPLED_IMAGE, ptr, count);
                if (result != Spvc.SPVC_SUCCESS)
                    throw new IllegalStateException(Spvc.spvc_context_get_last_error_string(spvcContext));

                SpvcReflectedResource.Buffer samplers = SpvcReflectedResource.create(
                        ptr.get(0), (int) count.get(0));

                for (var resource : samplers) {
                    var bindPoint = bindingMap.get(resource.nameString());
                    if (bindPoint != null) {
                        if (Spvc.spvc_compiler_get_binary_offset_for_decoration(compiler, resource.id(),
                                SpvDecorationBinding, offset)) {
                            //System.out.println("Patching sampler " + resource.nameString() + " to " + bindPoint);
                            spirv.put(offset.get(0), bindPoint);
                        }
                    }
                }

                Spvc.spvc_context_release_allocations(spvcContext);
            }
        }

        public void close() {
            Shaderc.shaderc_compile_options_release(this.shaderOptions);
            Shaderc.shaderc_compiler_release(this.shaderCompiler);
            Spvc.spvc_context_destroy(spvcContext);
        }
    }

    private record ShaderStage(VkShaderType type, Identifier path, String source) {
    }
}
