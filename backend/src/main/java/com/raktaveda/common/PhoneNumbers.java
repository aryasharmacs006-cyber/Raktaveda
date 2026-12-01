package com.raktaveda.common;

import java.util.Optional;
import java.util.regex.Pattern;

public final class PhoneNumbers {

    private static final Pattern E164 = Pattern.compile("^\\+[1-9][0-9]{7,14}$");
    private static final Pattern INDIAN_LOCAL = Pattern.compile("^[6-9][0-9]{9}$");
    private static final Pattern INDIAN_STD_LANDLINE = Pattern.compile("^0[1-9][0-9]{9}$");

    private PhoneNumbers() {
    }

    /**
     * Cleans a phone number into E.164 form (a plus sign, country code, digits, for
     * example +919876543210). A bare 10-digit Indian mobile number gets +91 added.
     * Returns empty when the number is not valid.
     * Needs review before real use: only Indian local numbers are auto-completed.
     */
    public static Optional<String> normalize(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String s = raw.replaceAll("[\\s\\-()]", "");
        if (s.length() == 11 && s.startsWith("0")) {
            s = s.substring(1);
        }
        if (INDIAN_LOCAL.matcher(s).matches()) {
            s = "+91" + s;
        }
        return E164.matcher(s).matches() ? Optional.of(s) : Optional.empty();
    }

    /**
     * Like {@link #normalize(String)}, and also accepts 11-digit Indian STD landlines
     * (for example 011-26588500 or 0755-2540000) for hospital and blood bank registration.
     */
    public static Optional<String> normalizeInstitution(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String s = raw.replaceAll("[\\s\\-()]", "");
        if (INDIAN_STD_LANDLINE.matcher(s).matches()) {
            s = "+91" + s.substring(1);
        } else if (INDIAN_LOCAL.matcher(s).matches()) {
            s = "+91" + s;
        }
        return E164.matcher(s).matches() ? Optional.of(s) : Optional.empty();
    }
}
