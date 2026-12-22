package me.cortex.nvidium.vk;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vulkan.VulkanCommandEncoder;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import me.cortex.nvidium.mixin.minecraft.GpuDeviceAccessor;
import me.cortex.nvidium.vk.buffers.VkBuffer;
import me.cortex.nvidium.vk.buffers.VkDeviceOnlyMappedBuffer;
import me.cortex.nvidium.vk.buffers.VkPersistentClientMappedBuffer;
import me.cortex.nvidium.vk.buffers.VkSparseAddressableBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.util.function.Supplier;

import static org.lwjgl.vulkan.VK10.vkCmdCopyBuffer;
import static org.lwjgl.vulkan.VK13.*;

public class VkRenderDevice {
    private final VulkanDevice vkDevice;

    public VkRenderDevice() {
        vkDevice = (VulkanDevice) ((GpuDeviceAccessor) RenderSystem.getDevice()).nvidium$getGpuDeviceBackend();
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

    public VkSparseAddressableBuffer createSparseBuffer(VkFencePool fencePool, long size, int bufferUsage, int allocFlags, Supplier<String> label) {
        return new VkSparseAddressableBuffer(fencePool, size, bufferUsage, allocFlags, label);
    }

    public VkDeviceOnlyMappedBuffer createDeviceOnlyMappedBuffer(long size, int bufferUsage, int allocFlags, Supplier<String> label) {
        return new VkDeviceOnlyMappedBuffer(size, bufferUsage, allocFlags, label);
    }
}
