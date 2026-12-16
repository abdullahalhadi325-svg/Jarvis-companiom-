package com.hadi.jarvis;

import java.util.Calendar;
import java.util.Locale;

/**
 * Prayer times, University of Islamic Sciences, Karachi method:
 * Fajr / Isha sun angle 18 degrees, Hanafi Asr (shadow factor 2).
 * Standard PrayTimes solar-position maths, pure Java, no network.
 * Times are returned as 24-hour "HH:mm" in the Calendar's timezone.
 */
public final class Prayer {

    public static final String[] NAMES = {
            "Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"
    };

    public static final String[] NAMES_BN = {
            "ফজর", "সূর্যোদয়", "যোহর", "আসর", "মাগরিব", "এশা"
    };

    private static final double FAJR_ANGLE = 18.0;   // Karachi
    private static final double ISHA_ANGLE = 18.0;   // Karachi
    private static final double SUNRISE_ANGLE = 0.833;
    private static final double ASR_FACTOR = 2.0;    // Hanafi

    private Prayer() {}

    /**
     * @param lat latitude in degrees (north positive)
     * @param lon longitude in degrees (east positive)
     * @param cal the day (its timezone is honoured, incl. DST)
     * @return String[6] of "HH:mm" aligned with {@link #NAMES}
     */
    public static String[] times(double lat, double lon, Calendar cal) {
        Calendar c = cal == null ? Calendar.getInstance() : cal;
        int year = c.get(Calendar.YEAR);
        int month = c.get(Calendar.MONTH) + 1;
        int day = c.get(Calendar.DAY_OF_MONTH);
        double tzHours = c.getTimeZone().getOffset(c.getTimeInMillis()) / 3600000.0;

        double jDate = julian(year, month, day) - lon / (15.0 * 24.0);

        // Initial guesses (fraction of day) refined once, PrayTimes style.
        double[] t = {5.0 / 24, 6.0 / 24, 12.0 / 24, 13.0 / 24, 18.0 / 24, 18.0 / 24};
        for (int pass = 0; pass < 2; pass++) {
            double fajr = sunAngleTime(jDate, t[0], lat, -FAJR_ANGLE, true);
            double sunrise = sunAngleTime(jDate, t[1], lat, -SUNRISE_ANGLE, true);
            double dhuhr = midDay(jDate, t[2]);
            double asr = asrTime(jDate, t[3], lat);
            double maghrib = sunAngleTime(jDate, t[4], lat, -SUNRISE_ANGLE, false);
            double isha = sunAngleTime(jDate, t[5], lat, -ISHA_ANGLE, false);
            t = new double[]{fajr, sunrise, dhuhr, asr, maghrib, isha};
        }

        String[] out = new String[6];
        for (int k = 0; k < 6; k++) {
            double hours = t[k] * 24.0 + tzHours - lon / 15.0;
            out[k] = format(hours);
        }
        return out;
    }

    /** Convenience: "ফজর 05:12 · সূর্যোদয় 06:31 · ..." for display / speech. */
    public static String summary(double lat, double lon, Calendar cal) {
        String[] t = times(lat, lon, cal);
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < 6; k++) {
            if (k > 0) sb.append(" · ");
            sb.append(NAMES_BN[k]).append(' ').append(t[k]);
        }
        return sb.toString();
    }

    /** Name + time of the next prayer from now, or tomorrow's Fajr. */
    public static String next(double lat, double lon, Calendar now) {
        Calendar c = now == null ? Calendar.getInstance() : now;
        String[] t = times(lat, lon, c);
        int nowMin = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        int[] idx = {0, 2, 3, 4, 5}; // skip Sunrise
        for (int k : idx) {
            int m = toMinutes(t[k]);
            if (m > nowMin) {
                return NAMES_BN[k] + " " + t[k]
                        + " (আর " + humanGap(m - nowMin) + ")";
            }
        }
        Calendar tomorrow = (Calendar) c.clone();
        tomorrow.add(Calendar.DAY_OF_MONTH, 1);
        String fajr = times(lat, lon, tomorrow)[0];
        int gap = (24 * 60 - nowMin) + toMinutes(fajr);
        return NAMES_BN[0] + " " + fajr + " (আর " + humanGap(gap) + ")";
    }

    // ---- Solar maths ---------------------------------------------------------

    private static double julian(int year, int month, int day) {
        if (month <= 2) {
            year -= 1;
            month += 12;
        }
        double a = Math.floor(year / 100.0);
        double b = 2 - a + Math.floor(a / 4.0);
        return Math.floor(365.25 * (year + 4716))
                + Math.floor(30.6001 * (month + 1)) + day + b - 1524.5;
    }

    /** Returns {declination degrees, equation of time hours}. */
    private static double[] sunPosition(double jd) {
        double d = jd - 2451545.0;
        double g = fixAngle(357.529 + 0.98560028 * d);
        double q = fixAngle(280.459 + 0.98564736 * d);
        double l = fixAngle(q + 1.915 * sin(g) + 0.020 * sin(2 * g));
        double e = 23.439 - 0.00000036 * d;
        double ra = Math.toDegrees(Math.atan2(
                Math.cos(Math.toRadians(e)) * sin(l), cos(l))) / 15.0;
        ra = fixHour(ra);
        double decl = Math.toDegrees(Math.asin(sin(e) * sin(l)));
        double eqT = q / 15.0 - ra;
        return new double[]{decl, eqT};
    }

    private static double midDay(double jDate, double t) {
        double eqT = sunPosition(jDate + t)[1];
        return fixHour(12.0 - eqT) / 24.0;
    }

    private static double sunAngleTime(double jDate, double t, double lat,
                                       double angle, boolean morning) {
        double[] sp = sunPosition(jDate + t);
        double decl = sp[0];
        double noon = fixHour(12.0 - sp[1]) / 24.0;
        double cosH = (sin(angle) - sin(decl) * sin(lat))
                / (cos(decl) * cos(lat));
        if (cosH < -1.0) cosH = -1.0;   // polar guard: clamp, never NaN
        if (cosH > 1.0) cosH = 1.0;
        double h = Math.toDegrees(Math.acos(cosH)) / 15.0 / 24.0;
        return morning ? noon - h : noon + h;
    }

    private static double asrTime(double jDate, double t, double lat) {
        double decl = sunPosition(jDate + t)[0];
        // Sun altitude (positive above horizon) when shadow = factor x object.
        double angle = Math.toDegrees(Math.atan(
                1.0 / (ASR_FACTOR + Math.tan(Math.toRadians(Math.abs(lat - decl))))));
        return sunAngleTime(jDate, t, lat, angle, false);
    }

    // ---- Helpers ---------------------------------------------------------------

    private static double sin(double deg) { return Math.sin(Math.toRadians(deg)); }
    private static double cos(double deg) { return Math.cos(Math.toRadians(deg)); }

    private static double fixAngle(double a) {
        a = a - 360.0 * Math.floor(a / 360.0);
        return a < 0 ? a + 360.0 : a;
    }

    private static double fixHour(double h) {
        h = h - 24.0 * Math.floor(h / 24.0);
        return h < 0 ? h + 24.0 : h;
    }

    private static String format(double hours) {
        if (Double.isNaN(hours) || Double.isInfinite(hours)) return "--:--";
        long totalMinutes = Math.round(fixHour(hours) * 60.0) % (24 * 60);
        return String.format(Locale.US, "%02d:%02d",
                totalMinutes / 60, totalMinutes % 60);
    }

    private static int toMinutes(String hhmm) {
        try {
            return Integer.parseInt(hhmm.substring(0, 2)) * 60
                    + Integer.parseInt(hhmm.substring(3, 5));
        } catch (Exception e) {
            return 0;
        }
    }

    private static String humanGap(int minutes) {
        if (minutes < 60) return minutes + " মিনিট";
        int h = minutes / 60;
        int m = minutes % 60;
        return m == 0 ? h + " ঘণ্টা" : h + " ঘণ্টা " + m + " মিনিট";
    }
}
