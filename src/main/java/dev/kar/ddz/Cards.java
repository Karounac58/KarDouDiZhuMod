package dev.kar.ddz;

import java.util.ArrayList;
import java.util.List;

import static java.lang.Long.bitCount;

/** One bit per physical card, from 3 to 2, followed by the two jokers. */
public final class Cards {
    static final long DECK = (1L << 54) - 1;
    static final long ROCKET = 3L << 52;
    static final String[] LABEL = "3 4 5 6 7 8 9 10 J Q K A 2 小王 大王".split(" ");

    static int rank(int id) { return id < 52 ? id / 4 : id - 39; }
    static long group(int rank) { return rank < 13 ? 15L << (4 * rank) : 1L << (39 + rank); }

    static List<Integer> ids(long cards) {
        List<Integer> result = new ArrayList<>();
        for (long bits = cards; bits != 0; bits ^= Long.highestOneBit(bits))
            result.add(63 - Long.numberOfLeadingZeros(bits));
        return result;
    }

    enum Kind {
        SINGLE("单张",1,0,1), PAIR("对子",2,0,1), TRIPLE("三张",3,0,1),
        ONE("三带一",3,1,1), TWO("三带二",3,2,1),
        RUN("顺子",1,0,5), PAIRS("连对",2,0,3), PLANE("飞机",3,0,2),
        WINGS("飞机带单",3,1,2), DOUBLE_WINGS("飞机带对",3,2,2),
        FOUR("四带二",4,1,1), FOUR_PAIRS("四带两对",4,2,1),
        BOMB("炸弹",4,0,1), JOKERS("王炸",1,0,2);

        final String label;
        final int copies, wing, min;
        Kind(String label, int copies, int wing, int min) {
            this.label = label;
            this.copies = copies;
            this.wing = wing;
            this.min = min;
        }
        int width() { return copies + wing * (copies == 4 ? 2 : 1); }
        int limit() { return min > 1 ? 12 : copies > 1 ? 13 : 15; }
    }

    record Move(Kind kind, int top, int size) {
        boolean bomb() { return kind == Kind.BOMB || kind == Kind.JOKERS; }
        boolean beats(Move other) {
            if (other == null) return true;
            if (kind == other.kind) return size == other.size && top > other.top;
            return kind == Kind.JOKERS || kind == Kind.BOMB && !other.bomb();
        }
    }

    static Move parse(long cards, Move previous) {
        int size = bitCount(cards);
        if ((cards & ~DECK) != 0 || size == 0 || size > 20) return null;
        if (cards == ROCKET) return new Move(Kind.JOKERS, 14, 2);
        // Some long runs of triples also admit a shorter plane with wings.
        if (previous != null && previous.kind == Kind.WINGS) {
            Move matching = match(Kind.WINGS, cards, size);
            if (matching != null) return matching;
        }
        for (Kind k : Kind.values()) {
            if (k == Kind.JOKERS) continue;
            Move result = match(k, cards, size);
            if (result != null) return result;
        }
        return null;
    }

    private static Move match(Kind k, long cards, int size) {
        int length = size / k.width();
        if (size % k.width() != 0 || length < k.min || k.min == 1 && length != 1) return null;
        for (int high = k.limit() - 1; high >= length - 1; high--) {
            if (form(cards, k, high, length) == cards) return new Move(k, high, size);
        }
        return null;
    }

    private static long pick(long bits, int count) {
        long result = 0;
        while (count-- > 0) {
            long low = Long.lowestOneBit(bits);
            result |= low;
            bits ^= low;
        }
        return result;
    }

    // Recognition and hints share the same shape constructor. Never attach cards from the body.
    private static long form(long hand, Kind k, int high, int length) {
        long result = 0;
        for (int r = high; r > high - length; r--) {
            long set = hand & group(r);
            if (bitCount(set) < k.copies) return 0;
            result |= pick(set, k.copies);
            hand &= ~set;
        }
        if (k.wing == 0) return result;
        int need = length * (k.copies == 4 ? 2 : 1);
        for (int r = 0; r < 15 && need > 0; r++) {
            long set = hand & group(r);
            if (bitCount(set) < k.wing) continue;
            int count = k.wing == 2 ? 1 : Math.min(need, bitCount(set));
            result |= pick(set, count * k.wing);
            need -= count;
        }
        return need == 0 ? result : 0;
    }

    static long suggest(long hand, Move previous) {
        Move all = parse(hand, previous);
        if (all != null && all.beats(previous)) return hand;
        if (previous == null) {
            long best = Long.lowestOneBit(hand);
            for (Kind k : Kind.values()) {
                if (k == Kind.JOKERS || k == Kind.BOMB) continue;
                int max = k.min == 1 ? 1 : Math.min(k.limit(), bitCount(hand) / k.width());
                for (int n = max; n >= k.min && n * k.width() > bitCount(best); n--) {
                    for (int top = n - 1; top < k.limit(); top++) {
                        long candidate = form(hand, k, top, n);
                        if (candidate != 0) { best = candidate; break; }
                    }
                }
            }
            return best;
        }
        if (previous.kind == Kind.JOKERS) return 0;
        Kind kind = previous.kind;
        for (int top = previous.top + 1; top < kind.limit(); top++) {
            long candidate = form(hand, kind, top, previous.size / kind.width());
            if (candidate != 0) return candidate;
        }
        if (kind != Kind.BOMB) {
            for (int r = 0; r < 13; r++)
                if ((hand & group(r)) == group(r)) return group(r);
        }
        return (hand & ROCKET) == ROCKET ? ROCKET : 0;
    }
}
