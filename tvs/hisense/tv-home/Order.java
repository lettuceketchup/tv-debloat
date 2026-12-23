package io.github.lettuceketchup.tvhome;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;

// Plain Java so test/OrderTest.java runs on the PC.
class Order {
    /** Configured apps first, in their order, then other installed ones; never missing or hidden ones. */
    static List<String> apply(Collection<String> configured, Collection<String> installed, Collection<String> hidden) {
        LinkedHashSet<String> out = new LinkedHashSet<>(configured);
        out.retainAll(installed);
        out.addAll(installed);
        out.removeAll(hidden);
        return new ArrayList<>(out);
    }

    /** The picture after last: the next in the list, or a random one that isn't last. */
    static String next(List<String> all, String last, boolean shuffle, Random random) {
        int at = all.indexOf(last); // -1 at first, or when it was removed
        if (!shuffle) return all.get((at + 1) % all.size());
        if (at < 0 || all.size() == 1) return all.get(random.nextInt(all.size()));
        return all.get((at + 1 + random.nextInt(all.size() - 1)) % all.size());
    }
}
