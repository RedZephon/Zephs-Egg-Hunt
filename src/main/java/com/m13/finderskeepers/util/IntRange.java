package com.m13.finderskeepers.util;

import java.util.Random;

/** An inclusive whole-number range written as {@code "3"} or {@code "1-4"}. */
public record IntRange(int min, int max) {

    public static final IntRange ONE = new IntRange(1, 1);

    public IntRange {
        if (max < min) {
            int t = min;
            min = max;
            max = t;
        }
    }

    public static IntRange parse(Object raw, IntRange fallback) {
        if (raw == null) return fallback;
        if (raw instanceof Number n) return new IntRange(n.intValue(), n.intValue());
        String s = raw.toString().trim();
        if (s.isEmpty()) return fallback;
        try {
            int dash = s.indexOf('-', 1);
            if (dash > 0) {
                return new IntRange(Integer.parseInt(s.substring(0, dash).trim()),
                        Integer.parseInt(s.substring(dash + 1).trim()));
            }
            int v = Integer.parseInt(s);
            return new IntRange(v, v);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("not a number or range: '" + s + "'");
        }
    }

    public int roll(Random random) {
        return min == max ? min : min + random.nextInt(max - min + 1);
    }

    @Override
    public String toString() {
        return min == max ? String.valueOf(min) : min + "-" + max;
    }
}
