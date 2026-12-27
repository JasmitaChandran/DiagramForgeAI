package dev.diagramforge.platform;

import java.util.UUID;
import java.util.regex.Pattern;

public final class Correlation {
    public static final String HEADER = "X-Correlation-ID";
    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private Correlation() {}

    public static boolean valid(String id) {
        return id != null && SAFE.matcher(id).matches();
    }

    public static String resolve(String id) {
        return valid(id) ? id : UUID.randomUUID().toString();
    }
}
