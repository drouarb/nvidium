package me.cortex.nvidium.vk.buffers;

import me.cortex.nvidium.vk.IResource;

public interface VkBuffer extends IResource {
    long getHandle();
    long getSize();
    long getDeviceAddress();
}