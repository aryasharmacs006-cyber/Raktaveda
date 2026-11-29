package com.raktaveda.dataimport;

import com.raktaveda.common.PhoneNumbers;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parses the 27-column official blood-banks.csv directory dataset.
 * Handles Windows-1252 encoding fallback, HTML entity unescaping, multi-line quoted addresses,
 * multiple/landline phone numbers, missing/duplicate licence numbers, and un-geocoded (0, 0) rows.
 */
public final class BloodBankCsvCatalog {

    private static final Charset CP1252 = Charset.forName("windows-1252");
    private static final Set<String> EMPTY_MARKERS = Set.of("", "NA", "N/A", "NIL", "-", "NONE", "NULL", "NOT AVAILABLE");
    private static final Pattern PHONE_SPLIT = Pattern.compile("[,;/|]+");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern LINE_BREAKS = Pattern.compile("\\s*[\\r\\n]+\\s*");

    public record BloodBankRecord(
            int srNo,
            String name,
            String state,
            String district,
            String city,
            String address,
            String pincode,
            String contactNo,
            String mobile,
            String helpline,
            String fax,
            String publicEmail,
            String website,
            String nodalOfficer,
            String nodalOfficerContact,
            String nodalOfficerMobile,
            String nodalOfficerEmail,
            String nodalOfficerQualification,
            String category,
            String bloodComponentAvailable,
            String apheresis,
            String serviceTime,
            String licenceNumber,
            String licenseObtainedDate,
            String licenseRenewalDate,
            String primaryPhone,
            String emergencyPhone,
            Double latitude,
            Double longitude
    ) {
        public boolean hasCoordinates() {
            return latitude != null && longitude != null;
        }
    }

    private BloodBankCsvCatalog() {
    }

    public static boolean isDirectoryHeader(List<String> normalizedHeaders) {
        return normalizedHeaders.contains("sr no") && normalizedHeaders.contains("blood bank name");
    }

    public static List<String> normalizeHeaders(List<String> rawHeaders) {
        return rawHeaders.stream()
                .map(h -> MULTI_SPACE.matcher(h == null ? "" : h.strip()).replaceAll(" ").toLowerCase(Locale.ROOT))
                .toList();
    }

    public static String decode(byte[] bytes) {
        CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return utf8.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return CP1252.decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    public static List<BloodBankRecord> parse(byte[] bytes) {
        List<List<String>> rows = CsvParser.parse(decode(bytes));
        if (rows.size() < 2) {
            return List.of();
        }
        List<String> headers = normalizeHeaders(rows.get(0));
        if (!isDirectoryHeader(headers)) {
            throw new IllegalArgumentException("Not a blood-banks.csv directory header");
        }

        List<BloodBankRecord> out = new ArrayList<>(rows.size() - 1);
        for (int i = 1; i < rows.size(); i++) {
            List<String> cells = rows.get(i);
            if (cells.size() != headers.size()) {
                continue;
            }
            Map<String, String> row = new HashMap<>(headers.size() * 2);
            for (int c = 0; c < headers.size(); c++) {
                row.put(headers.get(c), cells.get(c));
            }
            parseRow(row, i).ifPresent(out::add);
        }
        return out;
    }

    public static Optional<BloodBankRecord> parseRow(Map<String, String> row, int fallbackIndex) {
        String name = truncate(cleanSingleLine(row.get("blood bank name")), 200);
        if (name == null) {
            return Optional.empty();
        }

        int srNo = parsePositiveInt(row.get("sr no"), fallbackIndex);
        String state = truncate(cleanSingleLine(row.get("state")), 80);
        String district = truncate(cleanSingleLine(row.get("district")), 80);
        String city = truncate(cleanSingleLine(row.get("city")), 80);
        String address = truncate(cleanAddress(row.get("address")), 300);
        String pincode = truncate(cleanSingleLine(row.get("pincode")), 16);

        String contactNo = truncate(cleanSingleLine(row.get("contact no")), 150);
        String mobile = truncate(cleanSingleLine(row.get("mobile")), 80);
        String helpline = truncate(cleanSingleLine(row.get("helpline")), 60);
        String fax = truncate(cleanSingleLine(row.get("fax")), 60);
        String publicEmail = truncate(cleanSingleLine(row.get("email")), 254);
        String website = truncate(cleanWebsite(cleanSingleLine(row.get("website"))), 200);

        String nodalOfficer = truncate(cleanSingleLine(row.get("nodal officer")), 120);
        String nodalContact = truncate(cleanSingleLine(row.get("contact nodal officer")), 120);
        String nodalMobile = truncate(cleanSingleLine(row.get("mobile nodal officer")), 80);
        String nodalEmail = truncate(cleanSingleLine(row.get("email nodal officer")), 254);
        String nodalQual = truncate(cleanSingleLine(row.get("qualification nodal officer")), 120);

        String category = normalizeCategory(cleanSingleLine(row.get("category")));
        String component = normalizeYesNo(cleanSingleLine(row.get("blood component available")));
        String apheresis = normalizeYesNo(cleanSingleLine(row.get("apheresis")));
        String serviceTime = truncate(cleanSingleLine(row.get("service time")), 120);

        String rawLicence = truncate(cleanSingleLine(row.get("license #")), 100);
        String licenceNumber = rawLicence != null ? rawLicence : "UNLISTED-" + srNo;
        String licenseObtained = truncate(cleanSingleLine(row.get("date license obtained")), 60);
        String licenseRenewal = truncate(cleanSingleLine(row.get("date of renewal")), 120);

        String primaryPhone = pickCallablePhone(mobile, contactNo, nodalMobile, nodalContact, helpline);
        String emergencyPhone = pickCallablePhone(helpline, mobile, contactNo, nodalMobile, primaryPhone);

        Double lat = parseDoubleOrNull(row.get("latitude"));
        Double lon = parseDoubleOrNull(row.get("longitude"));
        if (!validCoordinatePair(lat, lon)) {
            lat = null;
            lon = null;
        }

        if (address == null) {
            address = buildFallbackAddress(city, district, state, pincode);
        }

        return Optional.of(new BloodBankRecord(
                srNo, name, state, district, city, address, pincode,
                contactNo, mobile, helpline, fax, publicEmail, website,
                nodalOfficer, nodalContact, nodalMobile, nodalEmail, nodalQual,
                category, component, apheresis, serviceTime,
                licenceNumber, licenseObtained, licenseRenewal,
                primaryPhone, emergencyPhone, lat, lon
        ));
    }

    static boolean validCoordinatePair(Double lat, Double lon) {
        if (lat == null || lon == null || !Double.isFinite(lat) || !Double.isFinite(lon)) {
            return false;
        }
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180) {
            return false;
        }
        if (Math.abs(lat) < 1e-6 && Math.abs(lon) < 1e-6) {
            return false;
        }
        // Catches copy-paste rows where latitude was duplicated into longitude (e.g. 21.725118, 21.725118).
        if (Math.abs(lat - lon) < 1e-5) {
            return false;
        }
        return true;
    }

    static String pickCallablePhone(String... candidates) {
        // First pass: prefer strict normalized mobile / E.164 numbers.
        for (String candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            for (String part : PHONE_SPLIT.split(candidate)) {
                Optional<String> normalized = PhoneNumbers.normalize(part.strip());
                if (normalized.isPresent()) {
                    return normalized.get();
                }
            }
        }
        // Second pass: fall back to clean callable landline/helpline digits (at least 3 digits, e.g. 102, 1910, 03192230628).
        for (String candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            for (String part : PHONE_SPLIT.split(candidate)) {
                String cleaned = part.strip().replaceAll("[^0-9+]", "");
                if (cleaned.length() >= 3 && cleaned.length() <= 20 && !cleaned.equals("0")) {
                    return cleaned;
                }
            }
        }
        return null;
    }

    private static String buildFallbackAddress(String city, String district, String state, String pincode) {
        List<String> parts = new ArrayList<>();
        if (city != null) {
            parts.add(city);
        }
        if (district != null && !district.equalsIgnoreCase(city)) {
            parts.add(district);
        }
        if (state != null) {
            parts.add(state);
        }
        String joined = String.join(", ", parts);
        if (pincode != null && !joined.isEmpty()) {
            joined = joined + " - " + pincode;
        }
        return truncate(joined.isEmpty() ? null : joined, 300);
    }

    private static String normalizeCategory(String raw) {
        if (raw == null) {
            return null;
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("gov")) {
            return "Government";
        }
        if (lower.contains("charit")) {
            return "Charity";
        }
        if (lower.contains("priv")) {
            return "Private";
        }
        return truncate(raw, 40);
    }

    private static String normalizeYesNo(String raw) {
        if (raw == null) {
            return null;
        }
        String up = raw.toUpperCase(Locale.ROOT);
        if ("YES".equals(up) || "Y".equals(up) || "1".equals(up)) {
            return "YES";
        }
        if ("NO".equals(up) || "N".equals(up)) {
            return "NO";
        }
        return null;
    }

    private static String cleanWebsite(String raw) {
        if (raw == null) {
            return null;
        }
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            return raw;
        }
        if (raw.contains(".")) {
            return "https://" + raw;
        }
        return null;
    }

    static String cleanAddress(String raw) {
        if (raw == null) {
            return null;
        }
        String unescaped = unescapeHtml(raw).strip();
        String joined = LINE_BREAKS.matcher(unescaped).replaceAll(", ");
        String collapsed = MULTI_SPACE.matcher(joined).replaceAll(" ").replaceAll("(,\\s*){2,}", ", ").strip();
        while (collapsed.endsWith(",")) {
            collapsed = collapsed.substring(0, collapsed.length() - 1).strip();
        }
        return isEmptyMarker(collapsed) ? null : collapsed;
    }

    static String cleanSingleLine(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = MULTI_SPACE.matcher(unescapeHtml(raw)).replaceAll(" ").strip();
        return isEmptyMarker(cleaned) ? null : cleaned;
    }

    static String unescapeHtml(String value) {
        return value
                .replace("&#39;", "'")
                .replace("&#039;", "'")
                .replace("&apos;", "'")
                .replace("&#34;", "\"")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">");
    }

    private static boolean isEmptyMarker(String value) {
        return value.isEmpty() || EMPTY_MARKERS.contains(value.toUpperCase(Locale.ROOT));
    }

    private static int parsePositiveInt(String raw, int fallback) {
        String cleaned = cleanSingleLine(raw);
        if (cleaned == null) {
            return fallback;
        }
        try {
            int val = Integer.parseInt(cleaned);
            return val > 0 ? val : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static Double parseDoubleOrNull(String raw) {
        String cleaned = cleanSingleLine(raw);
        if (cleaned == null) {
            return null;
        }
        try {
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen).strip();
    }
}
