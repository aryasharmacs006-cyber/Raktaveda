package com.raktaveda.search;

import com.raktaveda.common.ApiException;
import com.raktaveda.crypto.CryptoService;
import com.raktaveda.institution.InstitutionRegistrationService;
import com.raktaveda.search.SearchDtos.CategoryCount;
import com.raktaveda.search.SearchDtos.DirectoryFilters;
import com.raktaveda.search.SearchDtos.DirectoryPage;
import com.raktaveda.search.SearchDtos.NearbyInstitution;
import com.raktaveda.search.SearchDtos.StateCount;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Finds VERIFIED hospitals and blood banks near a point or across the national directory.
 * Exposes only public institutional directory information (never donor or patient data).
 */
@Service
public class NearbyInstitutionService {

    static final double DEFAULT_RADIUS_KM = 10;
    static final double MAX_RADIUS_KM = 50;
    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 50;
    static final int DEFAULT_PAGE_SIZE = 24;
    static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> TYPES = Set.of("HOSPITAL", "BLOOD_BANK");

    private static final String BASE_COLUMNS = """
            id, name, type, address, public_phone_enc, source, has_coordinates,
            sr_no, state, district, city, pincode, category, blood_component_available,
            apheresis, service_time, contact_no, helpline, fax, public_email, website,
            licence_number, nodal_officer, nodal_officer_contact, nodal_officer_mobile,
            nodal_officer_email, nodal_officer_qualification, license_obtained_date,
            license_renewal_date,
            CASE WHEN has_coordinates AND location IS NOT NULL THEN ST_Y(location::geometry) ELSE NULL END AS lat,
            CASE WHEN has_coordinates AND location IS NOT NULL THEN ST_X(location::geometry) ELSE NULL END AS lon
            """;

    private final JdbcTemplate jdbc;
    private final CryptoService crypto;

    public NearbyInstitutionService(JdbcTemplate jdbc, CryptoService crypto) {
        this.jdbc = jdbc;
        this.crypto = crypto;
    }

    public List<NearbyInstitution> find(Double lat, Double lon, Double radiusKm, String type, Integer limit) {
        return find(lat, lon, radiusKm, type, null, null, null, null, null, limit);
    }

    public List<NearbyInstitution> find(Double lat, Double lon, Double radiusKm, String type,
                                        String category, Boolean component, Boolean apheresis,
                                        Boolean open24x7, String q, Integer limit) {
        Query query = validate(lat, lon, radiusKm, type, limit);

        StringBuilder sql = new StringBuilder("SELECT ").append(BASE_COLUMNS).append("""
                , ST_Distance(location, ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography) AS dist
                FROM institutions
                WHERE status = 'VERIFIED'
                  AND has_coordinates = true
                  AND location IS NOT NULL
                  AND ST_DWithin(location, ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography, ?)
                """);
        List<Object> args = new ArrayList<>(List.of(query.lon, query.lat, query.lon, query.lat, query.radiusKm * 1000));
        appendFilters(sql, args, query.type, null, null, null, category, component, apheresis, open24x7, null, q);
        sql.append(" ORDER BY dist LIMIT ?");
        args.add(query.limit);

        return jdbc.query(sql.toString(), (rs, n) -> mapRow(rs, true), args.toArray());
    }

    public DirectoryPage directory(String q, String state, String district, String city, String category,
                                   String type, Boolean component, Boolean apheresis, Boolean open24x7,
                                   Boolean hasCoordinates, Double lat, Double lon, Integer page, Integer size) {
        String cleanType = normalizeType(type);
        int pageNum = page == null ? 0 : Math.max(0, page);
        int pageSize = size == null ? DEFAULT_PAGE_SIZE : Math.min(MAX_PAGE_SIZE, Math.max(1, size));
        boolean hasRefPoint = validPoint(lat, lon);

        StringBuilder where = new StringBuilder(" WHERE status = 'VERIFIED'");
        List<Object> whereArgs = new ArrayList<>();
        appendFilters(where, whereArgs, cleanType, state, district, city, category, component, apheresis, open24x7, hasCoordinates, q);

        Long totalObj = jdbc.queryForObject("SELECT count(*) FROM institutions" + where, Long.class, whereArgs.toArray());
        long total = totalObj == null ? 0L : totalObj;
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / pageSize);

        StringBuilder dataSql = new StringBuilder("SELECT ").append(BASE_COLUMNS);
        List<Object> dataArgs = new ArrayList<>();
        if (hasRefPoint) {
            dataSql.append("""
                    , CASE WHEN has_coordinates AND location IS NOT NULL
                           THEN ST_Distance(location, ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography)
                           ELSE NULL END AS dist
                    """);
            dataArgs.add(lon);
            dataArgs.add(lat);
        } else {
            dataSql.append(", NULL::double precision AS dist");
        }
        dataSql.append(" FROM institutions").append(where);
        dataArgs.addAll(whereArgs);

        if (hasRefPoint) {
            dataSql.append(" ORDER BY dist ASC NULLS LAST, lower(name) ASC");
        } else {
            dataSql.append(" ORDER BY lower(coalesce(state, 'zzz')) ASC, lower(coalesce(city, 'zzz')) ASC, lower(name) ASC");
        }
        dataSql.append(" LIMIT ? OFFSET ?");
        dataArgs.add(pageSize);
        dataArgs.add((long) pageNum * pageSize);

        List<NearbyInstitution> items = jdbc.query(dataSql.toString(), (rs, n) -> mapRow(rs, hasRefPoint), dataArgs.toArray());
        return new DirectoryPage(items, total, pageNum, pageSize, totalPages);
    }

    public DirectoryFilters filters() {
        Map<String, Object> totals = jdbc.queryForMap("""
                SELECT count(*) AS total,
                       count(*) FILTER (WHERE has_coordinates AND location IS NOT NULL) AS geocoded,
                       count(*) FILTER (WHERE upper(coalesce(service_time, '')) LIKE '%24%7%' OR upper(coalesce(service_time, '')) LIKE '%24 HRS%' OR upper(coalesce(service_time, '')) LIKE '%24 HOURS%') AS open24x7,
                       count(*) FILTER (WHERE upper(coalesce(blood_component_available, '')) = 'YES') AS components,
                       count(*) FILTER (WHERE upper(coalesce(apheresis, '')) = 'YES') AS apheresis
                FROM institutions
                WHERE status = 'VERIFIED'
                """);

        List<StateCount> states = jdbc.query("""
                SELECT state, count(*) AS cnt
                FROM institutions
                WHERE status = 'VERIFIED' AND state IS NOT NULL AND state <> ''
                GROUP BY state
                ORDER BY state ASC
                """, (rs, n) -> new StateCount(rs.getString("state"), rs.getLong("cnt")));

        List<CategoryCount> categories = jdbc.query("""
                SELECT category, count(*) AS cnt
                FROM institutions
                WHERE status = 'VERIFIED' AND category IS NOT NULL AND category <> ''
                GROUP BY category
                ORDER BY cnt DESC, category ASC
                """, (rs, n) -> new CategoryCount(rs.getString("category"), rs.getLong("cnt")));

        Map<String, List<String>> districtsByState = new LinkedHashMap<>();
        jdbc.query("""
                SELECT DISTINCT state, district
                FROM institutions
                WHERE status = 'VERIFIED' AND state IS NOT NULL AND district IS NOT NULL
                ORDER BY state ASC, district ASC
                """, rs -> {
            String st = rs.getString("state");
            String dist = rs.getString("district");
            districtsByState.computeIfAbsent(st, k -> new ArrayList<>()).add(dist);
        });

        return new DirectoryFilters(
                ((Number) totals.get("total")).longValue(),
                ((Number) totals.get("geocoded")).longValue(),
                ((Number) totals.get("open24x7")).longValue(),
                ((Number) totals.get("components")).longValue(),
                ((Number) totals.get("apheresis")).longValue(),
                states,
                categories,
                districtsByState
        );
    }

    public NearbyInstitution getById(UUID id) {
        if (id == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "INSTITUTION_NOT_FOUND", "error.not_found");
        }
        String sql = "SELECT " + BASE_COLUMNS + ", NULL::double precision AS dist FROM institutions WHERE id = ? AND status = 'VERIFIED'";
        List<NearbyInstitution> rows = jdbc.query(sql, (rs, n) -> mapRow(rs, false), id);
        if (rows.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "INSTITUTION_NOT_FOUND", "error.not_found");
        }
        return rows.get(0);
    }

    private NearbyInstitution mapRow(ResultSet rs, boolean includeDistance) throws SQLException {
        String encPhone = rs.getString("public_phone_enc");
        String phone = encPhone == null ? null : crypto.decrypt(encPhone, InstitutionRegistrationService.PUBLIC_PHONE_CONTEXT);
        Double lat = rs.getObject("lat") == null ? null : rs.getDouble("lat");
        Double lon = rs.getObject("lon") == null ? null : rs.getDouble("lon");
        Double distKm = null;
        if (includeDistance && rs.getObject("dist") != null) {
            distKm = Math.round(rs.getDouble("dist") / 100.0) / 10.0;
        }
        Integer srNo = rs.getObject("sr_no") == null ? null : rs.getInt("sr_no");
        return new NearbyInstitution(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("type"),
                rs.getString("address"),
                phone,
                lat,
                lon,
                distKm,
                srNo,
                rs.getString("state"),
                rs.getString("district"),
                rs.getString("city"),
                rs.getString("pincode"),
                rs.getString("category"),
                rs.getString("blood_component_available"),
                rs.getString("apheresis"),
                rs.getString("service_time"),
                rs.getString("contact_no"),
                rs.getString("helpline"),
                rs.getString("fax"),
                rs.getString("public_email"),
                rs.getString("website"),
                rs.getString("licence_number"),
                rs.getString("nodal_officer"),
                rs.getString("nodal_officer_contact"),
                rs.getString("nodal_officer_mobile"),
                rs.getString("nodal_officer_email"),
                rs.getString("nodal_officer_qualification"),
                rs.getString("license_obtained_date"),
                rs.getString("license_renewal_date"),
                "REGISTERED".equals(rs.getString("source")),
                rs.getBoolean("has_coordinates")
        );
    }

    private static void appendFilters(StringBuilder sql, List<Object> args, String type, String state, String district,
                                      String city, String category, Boolean component, Boolean apheresis,
                                      Boolean open24x7, Boolean hasCoordinates, String q) {
        if (type != null) {
            sql.append(" AND type = ?");
            args.add(type);
        }
        if (state != null && !state.isBlank()) {
            sql.append(" AND lower(state) = lower(?)");
            args.add(state.strip());
        }
        if (district != null && !district.isBlank()) {
            sql.append(" AND lower(district) = lower(?)");
            args.add(district.strip());
        }
        if (city != null && !city.isBlank()) {
            sql.append(" AND lower(city) = lower(?)");
            args.add(city.strip());
        }
        if (category != null && !category.isBlank()) {
            sql.append(" AND lower(category) = lower(?)");
            args.add(category.strip());
        }
        if (Boolean.TRUE.equals(component)) {
            sql.append(" AND upper(coalesce(blood_component_available, '')) = 'YES'");
        }
        if (Boolean.TRUE.equals(apheresis)) {
            sql.append(" AND upper(coalesce(apheresis, '')) = 'YES'");
        }
        if (Boolean.TRUE.equals(open24x7)) {
            sql.append(" AND (upper(coalesce(service_time, '')) LIKE '%24%7%' OR upper(coalesce(service_time, '')) LIKE '%24 HRS%' OR upper(coalesce(service_time, '')) LIKE '%24 HOURS%')");
        }
        if (Boolean.TRUE.equals(hasCoordinates)) {
            sql.append(" AND has_coordinates = true AND location IS NOT NULL");
        } else if (Boolean.FALSE.equals(hasCoordinates)) {
            sql.append(" AND (has_coordinates = false OR location IS NULL)");
        }
        if (q != null && !q.isBlank()) {
            String pattern = "%" + q.strip().toLowerCase(Locale.ROOT) + "%";
            sql.append("""
                     AND (lower(name) LIKE ? OR lower(coalesce(city, '')) LIKE ? OR lower(coalesce(district, '')) LIKE ?
                          OR lower(coalesce(state, '')) LIKE ? OR lower(coalesce(address, '')) LIKE ?
                          OR lower(coalesce(pincode, '')) LIKE ? OR lower(licence_number) LIKE ?)
                    """);
            for (int i = 0; i < 7; i++) {
                args.add(pattern);
            }
        }
    }

    private static boolean validPoint(Double lat, Double lon) {
        return lat != null && lon != null && !lat.isNaN() && !lon.isNaN()
                && lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180;
    }

    private static String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String clean = type.trim().toUpperCase(Locale.ROOT);
        if (!TYPES.contains(clean)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TYPE_INVALID", "error.search.type_invalid");
        }
        return clean;
    }

    record Query(double lat, double lon, double radiusKm, String type, int limit) {
    }

    /** Checks the inputs and fills in the defaults. Package-visible so it can be tested without a database. */
    static Query validate(Double lat, Double lon, Double radiusKm, String type, Integer limit) {
        if (!validPoint(lat, lon)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LOCATION_INVALID", "error.search.location_invalid");
        }
        double radius = radiusKm == null ? DEFAULT_RADIUS_KM : radiusKm;
        if (Double.isNaN(radius) || radius <= 0 || radius > MAX_RADIUS_KM) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "RADIUS_INVALID", "error.search.radius_invalid");
        }
        String cleanType = normalizeType(type);
        int max = limit == null ? DEFAULT_LIMIT : limit;
        if (max < 1 || max > MAX_LIMIT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "error.validation.failed");
        }
        return new Query(lat, lon, radius, cleanType, max);
    }
}
