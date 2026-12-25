package me.cortex.nvidium.mixin.minecraft;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.device.BackendCreationException;
import com.mojang.renderpearl.backend.vulkan.VulkanBackend;
import com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets;
import com.mojang.renderpearl.backend.vulkan.VulkanPhysicalDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import com.mojang.renderpearl.backend.vulkan.init.VulkanFeature;
import com.mojang.renderpearl.backend.vulkan.init.VulkanPNextStruct;
import me.cortex.nvidium.Nvidium;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.VmaAllocatorCreateInfo;
import org.lwjgl.vulkan.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.Collection;
import java.util.Set;

import static org.lwjgl.util.vma.Vma.VMA_ALLOCATOR_CREATE_BUFFER_DEVICE_ADDRESS_BIT;
import static org.lwjgl.vulkan.VK11.vkGetPhysicalDeviceProperties2;

@Mixin(value = VulkanBackend.class)
public class MixinVulkanBackend {
    @Unique
    private static final FeatureSet NVIDIUM_REQUIRED = new FeatureSet(
            "Nvidium required",
            Set.of(EXTMeshShader.VK_EXT_MESH_SHADER_EXTENSION_NAME),
            Set.of(
                    new VulkanFeature(VulkanFeatureSets.VK10_FEATURES_STRUCT, "shaderInt64"),
                    new VulkanFeature(VulkanFeatureSets.VK10_FEATURES_STRUCT, "shaderInt16"),
                    new VulkanFeature(VulkanFeatureSets.VK10_FEATURES_STRUCT, "sparseBinding"),
                    new VulkanFeature(VulkanFeatureSets.VK10_FEATURES_STRUCT, "sparseResidencyBuffer"),
                    new VulkanFeature(VulkanFeatureSets.VK11_FEATURES_STRUCT, "storageBuffer16BitAccess"),
                    new VulkanFeature(VulkanFeatureSets.VK11_FEATURES_STRUCT, "uniformAndStorageBuffer16BitAccess"),
                    new VulkanFeature(VulkanFeatureSets.VK12_FEATURES_STRUCT, "shaderInt8"),
                    new VulkanFeature(VulkanFeatureSets.VK12_FEATURES_STRUCT, "storageBuffer8BitAccess"),
                    new VulkanFeature(VulkanFeatureSets.VK12_FEATURES_STRUCT, "uniformAndStorageBuffer8BitAccess"),
                    new VulkanFeature(VulkanFeatureSets.VK12_FEATURES_STRUCT, "bufferDeviceAddress"),
                    new VulkanFeature(new VulkanPNextStruct(VkPhysicalDeviceMeshShaderFeaturesEXT.class), "meshShader"),
                    new VulkanFeature(new VulkanPNextStruct(VkPhysicalDeviceMeshShaderFeaturesEXT.class), "taskShader")
            )
    );

    @Unique
    private static final FeatureSet NVIDIUM_REPRESENTATIVE_FRAGMENT_FEATURE = new FeatureSet(
            "Nvidium VK_NV_representative_fragment_test",
            Set.of(NVRepresentativeFragmentTest.VK_NV_REPRESENTATIVE_FRAGMENT_TEST_EXTENSION_NAME),
            Set.of(new VulkanFeature(
                    new VulkanPNextStruct(VkPhysicalDeviceRepresentativeFragmentTestFeaturesNV.class),
                    "representativeFragmentTest"
            ))
    );

    @Unique
    private static final FeatureSet NVIDIUM_FRAGMENT_SHADER_BARYCENTRIC_FEATURE = new FeatureSet(
            "Nvidium VK_KHR_fragment_shader_barycentric",
            Set.of(KHRFragmentShaderBarycentric.VK_KHR_FRAGMENT_SHADER_BARYCENTRIC_EXTENSION_NAME),
            Set.of(new VulkanFeature(
                    new VulkanPNextStruct(VkPhysicalDeviceFragmentShaderBarycentricFeaturesKHR.class),
                    "fragmentShaderBarycentric"
            ))
    );

    @ModifyArg(method = "createDevice(Lcom/mojang/renderpearl/api/device/GpuDebugOptions;)Lcom/mojang/renderpearl/api/device/GpuDevice;",
            at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/vulkan/init/FeatureSet;<init>(Ljava/lang/String;Ljava/util/Collection;)V"),
            index = 1
    )
    private Collection<FeatureSet> nvidium$injectVK(Collection<FeatureSet> enabledFeatureSets, @Local VulkanPhysicalDevice physicalDevice) {
        Set<String> supportedExtensions;
        try {
            supportedExtensions = VulkanUtils.enumerateExtensions(physicalDevice.vkPhysicalDevice());

            if (!NVIDIUM_REQUIRED.isSupported(physicalDevice.vkPhysicalDevice(), supportedExtensions)) {
                Nvidium.LOGGER.info("Missing Vulkan extensions:");
                for (String extension : NVIDIUM_REQUIRED.unsupportedExtensions(supportedExtensions)) {
                    Nvidium.LOGGER.info("  - {}", extension);
                }
                Nvidium.LOGGER.info("Missing Vulkan features:");
                for (VulkanFeature feature : NVIDIUM_REQUIRED.unsupportedFeatures(physicalDevice.vkPhysicalDevice())) {
                    Nvidium.LOGGER.info("  - {}", feature.name());
                }
                return enabledFeatureSets;
            } else {
                Nvidium.LOGGER.info("VK check extensions/features: all good");
            }
        } catch (BackendCreationException e) {
            Nvidium.LOGGER.error("Error while checking Vulkan extensions {}", e.toString());
            return enabledFeatureSets;
        }

        enabledFeatureSets.add(NVIDIUM_REQUIRED);
        Nvidium.IS_COMPATIBLE = true;
        Nvidium.IS_ENABLED = true;

        try {
            if (!NVIDIUM_FRAGMENT_SHADER_BARYCENTRIC_FEATURE.isSupported(physicalDevice.vkPhysicalDevice(), supportedExtensions)) {
                Nvidium.LOGGER.info("No VK_KHR_fragment_shader_barycentric feature, using compatibility mode");
            } else {
                Nvidium.LOGGER.info("Enabling VK_KHR_fragment_shader_barycentric");
                enabledFeatureSets.add(NVIDIUM_FRAGMENT_SHADER_BARYCENTRIC_FEATURE);
                Nvidium.SUPPORT_VK_KHR_fragment_shader_barycentric = true;
            }

            if (!NVIDIUM_REPRESENTATIVE_FRAGMENT_FEATURE.isSupported(physicalDevice.vkPhysicalDevice(), supportedExtensions)) {
                Nvidium.LOGGER.info("No VK_NV_representative_fragment_test feature, using compatibility mode");
            } else {
                Nvidium.LOGGER.info("Enabling VK_NV_representative_fragment_test");
                enabledFeatureSets.add(NVIDIUM_REPRESENTATIVE_FRAGMENT_FEATURE);
                Nvidium.SUPPORT_NV_representative_fragment_test = true;
            }

        } catch (BackendCreationException e) {
            Nvidium.LOGGER.error("Error while checking optional Vulkan extensions (still continuing) {}", e.toString());
        }

        initSubgroupSize(physicalDevice.vkPhysicalDevice());
        Nvidium.config.automatic_memory = false; // TODO REMOVE BUT SHOULD PREVENT CRASH SINCE NOT SUPPORTED YET
        return enabledFeatureSets;
    }

    @ModifyArg(method = "createVma(Lorg/lwjgl/vulkan/VkDevice;)J", at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/vma/Vma;vmaCreateAllocator(Lorg/lwjgl/util/vma/VmaAllocatorCreateInfo;Lorg/lwjgl/PointerBuffer;)I"), index = 0)
    private static VmaAllocatorCreateInfo nvidium$enableVMABDA(VmaAllocatorCreateInfo createInfo) {
        Nvidium.LOGGER.info("Enabling Vulkan VMA BDA");
        createInfo.flags(createInfo.flags() | VMA_ALLOCATOR_CREATE_BUFFER_DEVICE_ADDRESS_BIT);

        return createInfo;
    }

    @Unique
    private static void initSubgroupSize(VkPhysicalDevice physicalDevice) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPhysicalDeviceSubgroupProperties subgroupProperties = VkPhysicalDeviceSubgroupProperties.calloc(stack).sType$Default();

            VkPhysicalDeviceProperties2 properties = VkPhysicalDeviceProperties2.calloc(stack)
                    .sType$Default()
                    .pNext(subgroupProperties);

            vkGetPhysicalDeviceProperties2(physicalDevice, properties);

            Nvidium.SUBGROUP_SIZE = subgroupProperties.subgroupSize();
            Nvidium.LOGGER.info("SubGroup size is {}", Nvidium.SUBGROUP_SIZE);
        }
    }
}
