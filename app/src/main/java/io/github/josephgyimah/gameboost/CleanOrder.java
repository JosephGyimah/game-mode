package io.github.josephgyimah.gameboost;

import java.util.ArrayList;
import java.util.List;

/** Plain-Java ordering for the cache cleaner, unit-tested on the computer. */
final class CleanOrder {
    private CleanOrder() {
    }

    /** Biggest cache first; apps under nothing bytes are counted, not visited. Unknown sizes (-1) are visited last. */
    static Cleaner.Plan plan(List<String> packages, long[] sizes, long nothing) {
        List<Integer> keep = new ArrayList<>();
        int skipped = 0;
        long total = 0;
        for (int i = 0; i < packages.size(); i++) {
            if (sizes[i] >= 0 && sizes[i] < nothing) {
                skipped++;
                continue;
            }
            keep.add(i);
            total += Math.max(0, sizes[i]);
        }
        keep.sort((a, b) -> Long.compare(sizes[b], sizes[a]));
        List<String> visit = new ArrayList<>(keep.size());
        for (int i : keep) visit.add(packages.get(i));
        return new Cleaner.Plan(visit, skipped, total);
    }
}
