package me.cortex.nvidium.vk;

public abstract class VkObject extends TrackedObject implements IResource {
    protected final long id;

    protected VkObject(long id) {
        this.id = id;
    }

    public long getId() {
        return id;
    }
}
