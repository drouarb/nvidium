package me.cortex.nvidium.renderers;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.opengl.*;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import me.cortex.nvidium.gl.shader.Shader;
import me.cortex.nvidium.mixin.minecraft.FrontendGpuDeviceAccessor;
import me.cortex.nvidium.sodiumCompat.ShaderLoader;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.world.LevelRendererExtension;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.resources.Identifier;
import org.lwjgl.opengl.*;

import static me.cortex.nvidium.RenderPipeline.GL_DRAW_INDIRECT_ADDRESS_NV;
import static me.cortex.nvidium.gl.shader.ShaderType.*;
import static org.lwjgl.opengl.NVMeshShader.glMultiDrawMeshTasksIndirectNV;
import static org.lwjgl.opengl.NVVertexBufferUnifiedMemory.glBufferAddressRangeNV;

public class TranslucentTerrainRasterizer extends Phase {
    private final Shader[] shader = Shader.make()
            .addSource(TASK, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/task.glsl")))
            .addSource(MESH, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/mesh.glsl")))
            .addSource(FRAGMENT, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/frag.frag"),
                    ShaderDefines.builder()
                            .define("TRANSLUCENT_PASS")
                            .define("ALPHA_CUTOUT", 0.01f)
            ))
            .compileFragVariants("CHECK_WATER_MASK");

    private final Shader[][] oitShaders = new Shader[][] {
            Shader.make()
                    .addSource(TASK, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/task.glsl")))
                    .addSource(MESH, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/mesh.glsl")))
                    .addSource(FRAGMENT, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/frag.frag"),
                            ShaderDefines.builder()
                                    .define("TRANSLUCENT_PASS")
                                    .define("ALPHA_CUTOUT", 0.01f)
                                    .define("OIT")
                                    .define("OIT_TRANSMITTANCE_TARGET_COUNT", LevelRenderer.OIT_TRANSMITTANCE_TARGET_COUNT)
                                    .define("OIT_NUMBER_OF_DEPTH_BINS", LevelRenderer.OIT_NUMBER_OF_DEPTH_BINS)
                                    .define("OIT_ALPHA_ONLY")
                                    .define("OIT_DEPTH_BOUNDS")
                    ))
                    .compileFragVariants("CHECK_WATER_MASK"),
            Shader.make()
                    .addSource(TASK, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/task.glsl")))
                    .addSource(MESH, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/mesh.glsl")))
                    .addSource(FRAGMENT, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/frag.frag"),
                            ShaderDefines.builder()
                                    .define("TRANSLUCENT_PASS")
                                    .define("ALPHA_CUTOUT", 0.01f)
                                    .define("OIT")
                                    .define("OIT_TRANSMITTANCE_TARGET_COUNT", LevelRenderer.OIT_TRANSMITTANCE_TARGET_COUNT)
                                    .define("OIT_NUMBER_OF_DEPTH_BINS", LevelRenderer.OIT_NUMBER_OF_DEPTH_BINS)
                                    .define("OIT_ALPHA_ONLY")
                                    .define("OIT_TRANSMITTANCE")
                    ))
                    .compileFragVariants("CHECK_WATER_MASK"),
            Shader.make()
                    .addSource(TASK, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/task.glsl")))
                    .addSource(MESH, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/translucent/mesh.glsl")))
                    .addSource(FRAGMENT, ShaderLoader.parse(Identifier.fromNamespaceAndPath("nvidium", "terrain/frag.frag"),
                            ShaderDefines.builder()
                                    .define("TRANSLUCENT_PASS")
                                    .define("ALPHA_CUTOUT", 0.01f)
                                    .define("OIT")
                                    .define("OIT_TRANSMITTANCE_TARGET_COUNT", LevelRenderer.OIT_TRANSMITTANCE_TARGET_COUNT)
                                    .define("OIT_NUMBER_OF_DEPTH_BINS", LevelRenderer.OIT_NUMBER_OF_DEPTH_BINS)
                                    .define("OIT_ACCUMULATE")
                    ))
                    .compileFragVariants("CHECK_WATER_MASK")
    };

    public TranslucentTerrainRasterizer() {
    }

    //Translucency is rendered in a very cursed and incorrect way
    // it hijacks the unassigned indirect command dispatch and uses that to dispatch the translucent chunks as well
    public void raster(TerrainRenderPass pass, FrontendRenderPass renderPass, int regionCount, long commandAddr, OitStage stage, boolean useWaterMask) {
        GpuTextureView blockTexture = pass.getAtlas();
        GpuTextureView lightTexture = Minecraft.getInstance().gameRenderer.lightmap();

        GpuSampler terrainSampler = ((LevelRendererExtension)Minecraft.getInstance().levelRenderer).sodium$getTerrainSampler();
        setTexture(blockTexture, 0, terrainSampler);

        GlStateManager state = ((GlDevice)((FrontendGpuDeviceAccessor)RenderSystem.getDevice()).nvidium$getBackend()).stateManager();

        if (stage == null) { // Traditional translucency
            Shader s = shader[useWaterMask ? 1 : 0];
            s.bind();
            state._enableBlend(0);
            state._blendFuncSeparate(GL33C.GL_SRC_ALPHA, GL33C.GL_ONE_MINUS_SRC_ALPHA, GL33C.GL_ONE, GL33C.GL_ONE_MINUS_SRC_ALPHA);
            setTexture(lightTexture, 1, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            if (useWaterMask) {
                linkRenderpearlUniform(renderPass, s.getId(), "WaterMaskSampler", 8);
            }
            bindFogSamplers(renderPass, s.getId());
        } else { // Oit stuffs, we need to fetch all the uniforms from traditional FrontendRenderPass and bind them, because renderpearl only bind at draw time
            Shader oitShader = oitShaders[stage.ordinal()][useWaterMask ? 1 : 0];
            oitShader.bind();
            state._depthMask(false);
            if (useWaterMask) {
                linkRenderpearlUniform(renderPass, oitShader.getId(), "WaterMaskSampler", 8);
            }

            switch (stage) {
                case OitStage.DEPTH_BOUNDS:
                    state._enableBlend(0);
                    state._blendFuncSeparate(GL33C.GL_ONE, GL33C.GL_ONE, GL33C.GL_ONE, GL33C.GL_ONE);
                    state._blendEquationSeparate(GL14C.GL_MAX, GL14C.GL_MAX);
                    break;
                case OitStage.TRANSMITTANCE:
                    state._enableBlend(0);
                    state._enableBlend(1);
                    state._blendFuncSeparate(GL33C.GL_ONE, GL33C.GL_ONE, GL33C.GL_ONE, GL33C.GL_ONE);
                    state._blendEquationSeparate(GL33C.GL_FUNC_ADD, GL33C.GL_FUNC_ADD);
                    linkRenderpearlUniform(renderPass, oitShader.getId(), "DepthBoundsSampler", 2);
                    break;

                case OitStage.ACCUMULATE:
                    state._enableBlend(0);
                    state._blendFuncSeparate(GL33C.GL_ONE, GL33C.GL_ONE, GL33C.GL_ONE, GL33C.GL_ONE);
                    state._blendEquationSeparate(GL33C.GL_FUNC_ADD, GL33C.GL_FUNC_ADD);

                    setTexture(lightTexture, 1, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));

                    linkRenderpearlUniform(renderPass, oitShader.getId(), "DepthBoundsSampler", 2);
                    for (int i = 0; i < LevelRenderer.OIT_TRANSMITTANCE_TARGET_COUNT; i++) {
                        linkRenderpearlUniform(renderPass, oitShader.getId(), "Bins" + i, 3 + i);
                    }
                    bindFogSamplers(renderPass, oitShader.getId());
                    break;
            }
        }

        //the +8*6 is to offset to the unassigned dispatch
        glBufferAddressRangeNV(GL_DRAW_INDIRECT_ADDRESS_NV, 0, commandAddr, regionCount*8L);//Bind the command buffer
        timing.marker();
        glMultiDrawMeshTasksIndirectNV( 0, regionCount, 0);
        timing.marker();
        timing.tick();
    }

    public void delete() {
        super.delete();
        for (var s : shader) {
            s.delete();
        }
        for (var sh : oitShaders) {
            for (var s : sh) {
                s.delete();
            }
        }
    }
}
