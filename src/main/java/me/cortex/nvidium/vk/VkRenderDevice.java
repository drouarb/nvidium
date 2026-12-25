package me.cortex.nvidium.vk;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import me.cortex.nvidium.mixin.minecraft.FrontendGpuDeviceAccessor;
import me.cortex.nvidium.mixin.minecraft.FrontendRenderPassAccessor;
import me.cortex.nvidium.vk.buffers.VkBuffer;
import me.cortex.nvidium.vk.buffers.VkDeviceOnlyMappedBuffer;
import me.cortex.nvidium.vk.buffers.VkPersistentClientMappedBuffer;
import me.cortex.nvidium.vk.buffers.VkSparseAddressableBuffer;
import net.minecraft.client.Minecraft;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.util.function.Supplier;

import static org.lwjgl.vulkan.VK10.vkCmdCopyBuffer;
import static org.lwjgl.vulkan.VK13.*;

public class VkRenderDevice {
    private final VulkanDevice vkDevice;

    public VkRenderDevice() {
        vkDevice = (VulkanDevice) ((FrontendGpuDeviceAccessor) RenderSystem.getDevice()).nvidium$getGpuDeviceBackend();
    }

    public VulkanDevice getVkDevice() {
        return vkDevice;
    }

    public VkPersistentClientMappedBuffer createClientMappedBuffer(long size, int bufferUsage, int allocFlags, Supplier<String> label) {
        return new VkPersistentClientMappedBuffer(size, bufferUsage, allocFlags, label);
    }

    public void barrierAll(VkCommandBuffer commandBuffer) {
        this.barrier(commandBuffer,
                VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT,
                VK_ACCESS_2_MEMORY_READ_BIT | VK_ACCESS_2_MEMORY_WRITE_BIT,
                VK_PIPELINE_STAGE_2_ALL_COMMANDS_BIT,
                VK_ACCESS_2_MEMORY_READ_BIT | VK_ACCESS_2_MEMORY_WRITE_BIT
        );
    }

    public void barrier(VkCommandBuffer commandBuffer, long srcStageMask, long srcAccessMask, long dstStageMask, long dstAccessMask) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkMemoryBarrier2.Buffer memoryBarrier = VkMemoryBarrier2.calloc(1, stack)
                    .sType$Default();

            memoryBarrier.srcStageMask(srcStageMask);
            memoryBarrier.srcAccessMask(srcAccessMask);
            memoryBarrier.dstStageMask(dstStageMask);
            memoryBarrier.dstAccessMask(dstAccessMask);

            VkDependencyInfo depInfo = VkDependencyInfo.calloc(stack).sType$Default();
            depInfo.pMemoryBarriers(memoryBarrier);

            KHRSynchronization2.vkCmdPipelineBarrier2KHR(commandBuffer, depInfo);
        }
    }

    public void bufferBarrier(VkCommandBuffer commandBuffer, long srcStageMask, long srcAccessMask, long dstStageMask, long dstAccessMask, VkBuffer... buffers) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkBufferMemoryBarrier2.Buffer barriers = VkBufferMemoryBarrier2.calloc(buffers.length, stack);

            for (int i = 0; i < buffers.length; i++) {
                barriers.get(i)
                        .sType$Default()
                        .srcStageMask(srcStageMask)
                        .srcAccessMask(srcAccessMask)
                        .dstStageMask(dstStageMask)
                        .dstAccessMask(dstAccessMask)
                        .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                        .dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                        .buffer(buffers[i].getHandle())
                        .offset(0)
                        .size(VK_WHOLE_SIZE);
            }

            VkDependencyInfo depInfo = VkDependencyInfo.calloc(stack)
                    .sType$Default()
                    .pBufferMemoryBarriers(barriers);

            KHRSynchronization2.vkCmdPipelineBarrier2KHR(commandBuffer, depInfo);
        }
    }

    public void copyBuffer(VkBuffer src, VkBuffer dst, long srcOffset, long dstOffset, long size) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VulkanCommandEncoder cmdEncoder = vkDevice.createCommandEncoder();

            VkBufferCopy.Buffer copyRegion = VkBufferCopy.calloc(1, stack)
                    .srcOffset(srcOffset)
                    .dstOffset(dstOffset)
                    .size(size);

            vkCmdCopyBuffer(
                    cmdEncoder.commandBuffer(),
                    src.getHandle(),
                    dst.getHandle(),
                    copyRegion
            );
        }
    }

    public void beginRendering(VkCommandBuffer commandBuffer, FrontendRenderPass renderPass) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkRenderingInfo renderingInfo = VkRenderingInfo.calloc(stack)
                    .sType$Default();

            RenderPass.RenderArea area = ((FrontendRenderPassAccessor)renderPass).nvidium$getRenderArea();
            renderingInfo.renderArea().offset().set(area.x(), area.y());
            renderingInfo.renderArea().extent().set(area.width(), area.height());

            renderingInfo.layerCount(1);
            renderingInfo.viewMask(0);

            var colorAttachments = ((FrontendRenderPassAccessor)renderPass).nvidium$getColorAttachments();
            VkRenderingAttachmentInfo.Buffer colorAttachmentInfo = VkRenderingAttachmentInfo.calloc(colorAttachments.size(), stack);
            for (int i = 0; i < colorAttachments.size(); i++) {
                colorAttachmentInfo.position(i)
                        .sType$Default();

                if (colorAttachments.get(i) == null)
                    continue;

                colorAttachmentInfo
                        .imageView(((VulkanGpuTextureView)colorAttachments.get(i).textureView()).vkImageView())
                        .imageLayout(VK_IMAGE_LAYOUT_GENERAL)
                        .loadOp(VK_ATTACHMENT_LOAD_OP_LOAD)
                        .storeOp(VK_ATTACHMENT_STORE_OP_STORE);
            }
            colorAttachmentInfo.position(0);
            renderingInfo.pColorAttachments(colorAttachmentInfo);

            if (((FrontendRenderPassAccessor) renderPass).nvidium$hasDepthAttachment()) {
                VulkanGpuTextureView mainDepth = (VulkanGpuTextureView)Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTextureView();

                VkRenderingAttachmentInfo depthAttachmentInfo = VkRenderingAttachmentInfo.calloc(stack)
                        .sType$Default()
                        .imageView(mainDepth.vkImageView())
                        .imageLayout(VK_IMAGE_LAYOUT_GENERAL)
                        .loadOp(VK_ATTACHMENT_LOAD_OP_LOAD)
                        .storeOp(VK_ATTACHMENT_STORE_OP_STORE);
                renderingInfo.pDepthAttachment(depthAttachmentInfo);
            }

            KHRDynamicRendering.vkCmdBeginRenderingKHR(commandBuffer, renderingInfo);
        }
    }

    public void endRendering(VkCommandBuffer commandBuffer) {
        KHRDynamicRendering.vkCmdEndRenderingKHR(commandBuffer);
    }

    public VkSparseAddressableBuffer createSparseBuffer(VkFencePool fencePool, long size, int bufferUsage, int allocFlags, Supplier<String> label) {
        return new VkSparseAddressableBuffer(fencePool, size, bufferUsage, allocFlags, label);
    }

    public VkDeviceOnlyMappedBuffer createDeviceOnlyMappedBuffer(long size, int bufferUsage, int allocFlags, Supplier<String> label) {
        return new VkDeviceOnlyMappedBuffer(size, bufferUsage, allocFlags, label);
    }
}
