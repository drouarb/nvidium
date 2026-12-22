package me.cortex.nvidium.util;

import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

public class TickableManager {
    private static final Set<ITickable> TICKABLES = new LinkedHashSet<>();
    public static void register(ITickable stream) {
        TICKABLES.add(stream);
    }
    public static void remove(ITickable stream) {
        TICKABLES.remove(stream);
    }

    public static void TickAll() {//Should be called at the very end of the frame
        var iter = TICKABLES.iterator();
        while (iter.hasNext()) {
            iter.next().tick();
        }
    }
}
