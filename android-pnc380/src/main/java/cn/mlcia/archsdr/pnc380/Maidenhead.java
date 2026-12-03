package cn.mlcia.archsdr.pnc380;

import java.util.Locale;

/** Maidenhead locator conversion and great-circle helpers. */
final class Maidenhead {
    private static final double EARTH_RADIUS_KM = 6371.0088;

    private Maidenhead() {}

    static String normalize(String value) {
        if (value == null) return "";
        String grid = value.trim().replace(" ", "").toUpperCase(Locale.US);
        if (grid.length() >= 6) {
            grid = grid.substring(0, 4)
                    + Character.toLowerCase(grid.charAt(4))
                    + Character.toLowerCase(grid.charAt(5))
                    + grid.substring(6);
        }
        return grid;
    }

    static boolean isValid(String value) {
        String grid = normalize(value);
        int length = grid.length();
        if (length != 4 && length != 6 && length != 8) return false;
        if ("RR73".equalsIgnoreCase(grid)) return false;
        for (int i = 0; i < length; i++) {
            char c = Character.toUpperCase(grid.charAt(i));
            if ((i == 0 || i == 1) && (c < 'A' || c > 'R')) return false;
            if ((i == 2 || i == 3 || i == 6 || i == 7) && !Character.isDigit(c)) return false;
            if ((i == 4 || i == 5) && (c < 'A' || c > 'X')) return false;
        }
        return true;
    }
    static double[] center(String value) {
        String grid = normalize(value);
        if (!isValid(grid)) return null;
        double lon = -180.0 + (grid.charAt(0) - 'A') * 20.0;
        double lat = -90.0 + (grid.charAt(1) - 'A') * 10.0;
        lon += (grid.charAt(2) - '0') * 2.0;
        lat += (grid.charAt(3) - '0') * 1.0;
        double width = 2.0;
        double height = 1.0;
        if (grid.length() >= 6) {
            lon += (Character.toUpperCase(grid.charAt(4)) - 'A') * (5.0 / 60.0);
            lat += (Character.toUpperCase(grid.charAt(5)) - 'A') * (2.5 / 60.0);
            width = 5.0 / 60.0;
            height = 2.5 / 60.0;
        }
        if (grid.length() >= 8) {
            lon += (grid.charAt(6) - '0') * (5.0 / 600.0);
            lat += (grid.charAt(7) - '0') * (2.5 / 600.0);
            width = 5.0 / 600.0;
            height = 2.5 / 600.0;
        }
        return new double[]{lat + height / 2.0, lon + width / 2.0};
    }

    static double distanceKm(String gridA, String gridB) {
        double[] a = center(gridA);
        double[] b = center(gridB);
        if (a == null || b == null) return Double.NaN;
        return distanceKm(a[0], a[1], b[0], b[1]);
    }

    static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dp = Math.toRadians(lat2 - lat1);
        double dl = Math.toRadians(lon2 - lon1);
        double h = Math.sin(dp / 2) * Math.sin(dp / 2)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1.0, Math.sqrt(h)));
    }

    static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dl = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dl) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }
}


