package me.cortex.nvidium.vk;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import me.cortex.nvidium.Nvidium;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkFenceCreateInfo;

import java.nio.LongBuffer;

import static org.lwjgl.vulkan.VK10.*;

public class VkFencePool extends TrackedObject {
    private final VulkanDevice device;

    private final LongArrayFIFOQueue POOL = new LongArrayFIFOQueue();
    private final LongOpenHashSet INFLIGHT = new LongOpenHashSet();

    public VkFencePool(VulkanDevice device) {
        this.device = device;
    }

    public long acquire() {
        if (POOL.isEmpty()) {
            allocate();
        }

        long fence = POOL.dequeueLong();
        INFLIGHT.add(fence);
        if (INFLIGHT.size() > 1000) {
            Nvidium.LOGGER.warn("{} VkFence inflight, check we are not leaking", INFLIGHT.size());
        }
        return fence;
    }

    public void release(long fence) {
        INFLIGHT.remove(fence);
        vkResetFences(device.vkDevice(), fence);
        POOL.enqueue(fence);
    }

    public boolean check(long fence) {
        int result = vkGetFenceStatus(device.vkDevice(), fence);
        if (result == VK_NOT_READY) {
            return false;
        }
        VulkanUtils.crashIfFailure(device, result, "Failed to query fence status");
        return result == VK_SUCCESS;
    }

    private void allocate() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkFenceCreateInfo createInfo = VkFenceCreateInfo.calloc(stack)
                    .sType$Default()
                    .flags(0);

            LongBuffer pFence = stack.mallocLong(1);

            int result = vkCreateFence(device.vkDevice(), createInfo, null, pFence);
            VulkanUtils.crashIfFailure(device, result, "Failed to create fence");

            POOL.enqueue(pFence.get(0));
        }
    }

    @Override
    public void free() {
        super.free0();
        while (!POOL.isEmpty()) {
            vkDestroyFence(device.vkDevice(), POOL.dequeueLong(), null);
        }
        INFLIGHT.forEach(fence -> vkDestroyFence(device.vkDevice(), fence, null));
    }
}
