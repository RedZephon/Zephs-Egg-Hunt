package com.m13.finderskeepers.theme;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * When a theme runs on its own. Pure date logic (no Bukkit), so it is unit-tested.
 *
 * <p>Yearly windows use {@code start}/{@code end} day specs; a window that ends before it starts
 * wraps into the next year (Dec 1 → Jan 6). Day specs:
 * <ul>
 *   <li>{@code "12-01"}: month-day, every year</li>
 *   <li>{@code "easter"}, {@code "easter-7"}, {@code "easter+7"}: days relative to Easter Sunday</li>
 * </ul>
 * One-off windows go in {@code windows} as {@code "2027-02-06/2027-02-20"} (used for dates that
 * move every year with no formula here, such as Lunar New Year). Both day ends are inclusive.
 */
public final class Schedule {

    private static final Pattern EASTER = Pattern.compile("easter\\s*([+-]\\s*\\d+)?");
    private static final Pattern MONTH_DAY = Pattern.compile("(\\d{1,2})-(\\d{1,2})");

    private final boolean enabled;
    private final String start;
    private final String end;
    private final List<LocalDate[]> oneOff;

    public Schedule(boolean enabled, String start, String end, List<String> windows) {
        this.enabled = enabled;
        this.start = blankToNull(start);
        this.end = blankToNull(end);
        this.oneOff = new ArrayList<>();
        if (windows != null) {
            for (String w : windows) {
                String[] parts = w.split("/");
                if (parts.length != 2) throw new IllegalArgumentException("window '" + w + "' must be FROM/TO, e.g. 2027-02-06/2027-02-20");
                try {
                    oneOff.add(new LocalDate[]{LocalDate.parse(parts[0].trim()), LocalDate.parse(parts[1].trim())});
                } catch (DateTimeParseException e) {
                    throw new IllegalArgumentException("window '" + w + "' has a date that isn't YYYY-MM-DD");
                }
            }
        }
        if ((this.start == null) != (this.end == null)) {
            throw new IllegalArgumentException("schedule needs both start and end (or neither)");
        }
        if (this.start != null) {
            resolve(this.start, 2026); // validate early
            resolve(this.end, 2026);
        }
    }

    public static Schedule disabled() {
        return new Schedule(false, null, null, List.of());
    }

    public boolean enabled() {
        return enabled && (start != null || !oneOff.isEmpty());
    }

    /** A run of the theme. {@code end} is exclusive (midnight after the last day). */
    public record Window(ZonedDateTime start, ZonedDateTime end) {
        public boolean contains(ZonedDateTime t) {
            return !t.isBefore(start) && t.isBefore(end);
        }

        /** Season year: the year the window starts in (Christmas Dec 2026–Jan 2027 is 2026). */
        public int year() {
            return start.getYear();
        }
    }

    /** All windows that could matter around {@code now} (last year through next year), sorted. */
    public List<Window> windowsAround(ZonedDateTime now) {
        List<Window> out = new ArrayList<>();
        if (!enabled()) return out;
        ZoneId zone = now.getZone();
        if (start != null) {
            for (int y = now.getYear() - 1; y <= now.getYear() + 1; y++) {
                LocalDate s = resolve(start, y);
                LocalDate e = resolve(end, y);
                if (e.isBefore(s)) e = resolve(end, y + 1);
                out.add(new Window(s.atStartOfDay(zone), e.plusDays(1).atStartOfDay(zone)));
            }
        }
        for (LocalDate[] w : oneOff) {
            out.add(new Window(w[0].atStartOfDay(zone), w[1].plusDays(1).atStartOfDay(zone)));
        }
        out.sort(Comparator.comparing(Window::start));
        return out;
    }

    public Optional<Window> current(ZonedDateTime now) {
        for (Window w : windowsAround(now)) if (w.contains(now)) return Optional.of(w);
        return Optional.empty();
    }

    public Optional<Window> next(ZonedDateTime now) {
        for (Window w : windowsAround(now)) if (w.start().isAfter(now)) return Optional.of(w);
        return Optional.empty();
    }

    static LocalDate resolve(String spec, int year) {
        String s = spec.trim().toLowerCase(Locale.ROOT);
        Matcher em = EASTER.matcher(s);
        if (em.matches()) {
            LocalDate easter = easterSunday(year);
            if (em.group(1) == null) return easter;
            return easter.plusDays(Integer.parseInt(em.group(1).replace(" ", "")));
        }
        Matcher md = MONTH_DAY.matcher(s);
        if (md.matches()) {
            int month = Integer.parseInt(md.group(1));
            int day = Integer.parseInt(md.group(2));
            try {
                return LocalDate.of(year, month, day);
            } catch (Exception e) {
                // Feb 29 on a non-leap year → Feb 28
                if (month == 2 && day == 29) return LocalDate.of(year, 2, 28);
                throw new IllegalArgumentException("'" + spec + "' is not a valid month-day");
            }
        }
        throw new IllegalArgumentException("'" + spec + "' should look like 12-01 or easter-7");
    }

    /** Easter Sunday (Gregorian calendar), anonymous Gregorian algorithm. */
    public static LocalDate easterSunday(int y) {
        int a = y % 19, b = y / 100, c = y % 100, d = b / 4, e = b % 4;
        int f = (b + 8) / 25, g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4, k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = ((h + l - 7 * m + 114) % 31) + 1;
        return LocalDate.of(y, month, day);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
