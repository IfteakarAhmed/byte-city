package com.goldenhour.trace;

import java.util.ArrayList;
import java.util.List;

/** One account's money, newest on top. */
final class MoneyStack {
    /** Far above any real amount, far below overflow. */
    private static final long ENDLESS = Long.MAX_VALUE / 4;

    private final List<Layer> topFirst = new ArrayList<>();

    static MoneyStack opening(long amount) {
        MoneyStack stack = new MoneyStack();
        if (amount > 0) {
            stack.topFirst.add(new Layer(null, false, amount, null));
        }
        return stack;
    }

    static MoneyStack endless() {
        return opening(ENDLESS);
    }

    void put(List<Layer> block) {
        topFirst.addAll(0, block);
    }

    long stolen() {
        return topFirst.stream().filter(Layer::stolen).mapToLong(Layer::amount).sum();
    }

    /** Takes from the top, past locked money. What the records cannot explain comes out as clean. */
    List<Layer> take(long amount, List<Hold> holds) {
        long[] locked = locked(holds);
        List<Layer> taken = new ArrayList<>();
        List<Layer> kept = new ArrayList<>();
        long missing = amount;
        for (int i = 0; i < topFirst.size(); i++) {
            Layer layer = topFirst.get(i);
            long part = Math.min(missing, layer.amount() - locked[i]);
            if (part > 0) {
                taken.add(layer.withAmount(part));
                missing -= part;
            }
            if (layer.amount() > part) {
                kept.add(layer.withAmount(layer.amount() - part));
            }
        }
        if (missing > 0) {
            taken.add(new Layer(null, false, missing, null));
        }
        topFirst.clear();
        topFirst.addAll(kept);
        return taken;
    }

    /** A freeze was placed on the stolen part of a transfer, so it locks that part first. */
    private long[] locked(List<Hold> holds) {
        long[] locked = new long[topFirst.size()];
        for (Hold hold : holds) {
            long open = lock(hold, hold.amount(), true, locked);
            lock(hold, open, false, locked);
        }
        return locked;
    }

    private long lock(Hold hold, long open, boolean stolen, long[] locked) {
        for (int i = 0; i < locked.length; i++) {
            Layer layer = topFirst.get(i);
            if (layer.stolen() == stolen && layer.ref() != null && hold.refs().contains(layer.ref())) {
                long part = Math.min(open, layer.amount() - locked[i]);
                locked[i] += part;
                open -= part;
            }
        }
        return open;
    }
}
