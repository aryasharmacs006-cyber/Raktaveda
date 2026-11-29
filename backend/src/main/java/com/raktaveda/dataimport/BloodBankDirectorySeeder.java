package com.raktaveda.dataimport;

import com.raktaveda.crypto.CryptoService;
import com.raktaveda.dataimport.BloodBankCsvCatalog.BloodBankRecord;
import com.raktaveda.institution.InstitutionRegistrationService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Loads the real official blood bank dataset from blood-banks.csv into the institutions table
 * on startup (idempotent upsert keyed by sr_no). Replaces the fictional TEST DATA institutions.
 */
@Component
@Order(10)
@ConditionalOnProperty(name = "raktaveda.seed.blood-banks", havingValue = "true", matchIfMissing = true)
public class BloodBankDirectorySeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BloodBankDirectorySeeder.class);

    private static final String UPSERT_SQL = """
            INSERT INTO institutions (
                sr_no, name, type, licence_number, public_phone_enc, emergency_phone_enc, address,
                location, has_coordinates, status, source, verified_at,
                state, district, city, pincode, category, blood_component_available, apheresis,
                service_time, contact_no, helpline, fax, website, public_email,
                nodal_officer, nodal_officer_contact, nodal_officer_mobile, nodal_officer_email,
                nodal_officer_qualification, license_obtained_date, license_renewal_date
            )
            VALUES (
                ?, ?, 'BLOOD_BANK', ?, ?, ?, ?,
                CASE WHEN ? THEN ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography ELSE NULL END,
                ?, 'VERIFIED', 'IMPORTED', now(),
                ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?,
                ?, ?, ?
            )
            ON CONFLICT (sr_no) WHERE sr_no IS NOT NULL DO UPDATE SET
                name = EXCLUDED.name,
                licence_number = EXCLUDED.licence_number,
                public_phone_enc = EXCLUDED.public_phone_enc,
                emergency_phone_enc = EXCLUDED.emergency_phone_enc,
                address = EXCLUDED.address,
                location = EXCLUDED.location,
                has_coordinates = EXCLUDED.has_coordinates,
                state = EXCLUDED.state,
                district = EXCLUDED.district,
                city = EXCLUDED.city,
                pincode = EXCLUDED.pincode,
                category = EXCLUDED.category,
                blood_component_available = EXCLUDED.blood_component_available,
                apheresis = EXCLUDED.apheresis,
                service_time = EXCLUDED.service_time,
                contact_no = EXCLUDED.contact_no,
                helpline = EXCLUDED.helpline,
                fax = EXCLUDED.fax,
                website = EXCLUDED.website,
                public_email = EXCLUDED.public_email,
                nodal_officer = EXCLUDED.nodal_officer,
                nodal_officer_contact = EXCLUDED.nodal_officer_contact,
                nodal_officer_mobile = EXCLUDED.nodal_officer_mobile,
                nodal_officer_email = EXCLUDED.nodal_officer_email,
                nodal_officer_qualification = EXCLUDED.nodal_officer_qualification,
                license_obtained_date = EXCLUDED.license_obtained_date,
                license_renewal_date = EXCLUDED.license_renewal_date
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final CryptoService crypto;
    private final boolean seedTestInstitutions;

    public BloodBankDirectorySeeder(
            JdbcTemplate jdbc,
            TransactionTemplate tx,
            CryptoService crypto,
            @Value("${raktaveda.seed.test-institutions:false}") boolean seedTestInstitutions) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.crypto = crypto;
        this.seedTestInstitutions = seedTestInstitutions;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (!seedTestInstitutions) {
            int removed = jdbc.update("DELETE FROM institutions WHERE source = 'IMPORTED' AND licence_number LIKE 'TEST-%'");
            if (removed > 0) {
                log.info("Removed {} fictional TEST DATA institutions in favor of blood-banks.csv.", removed);
            }
        }

        byte[] csvBytes = loadCsvBytes();
        if (csvBytes == null) {
            log.warn("blood-banks.csv not found on filesystem or classpath; skipping directory seed.");
            return;
        }

        List<BloodBankRecord> records = BloodBankCsvCatalog.parse(csvBytes);
        if (records.isEmpty()) {
            log.warn("blood-banks.csv contained no valid rows.");
            return;
        }

        Integer existing = jdbc.queryForObject("SELECT count(*) FROM institutions WHERE sr_no IS NOT NULL", Integer.class);
        if (existing != null && existing == records.size()) {
            log.info("Blood bank directory already loaded ({} entries).", existing);
            return;
        }

        upsertBatch(records);
        long geocoded = records.stream().filter(BloodBankRecord::hasCoordinates).count();
        log.info("Loaded {} real blood banks from blood-banks.csv ({} with map coordinates, {} directory-only).",
                records.size(), geocoded, records.size() - geocoded);
    }

    public void upsertBatch(List<BloodBankRecord> records) {
        tx.executeWithoutResult(status -> jdbc.batchUpdate(UPSERT_SQL, records, 500, (ps, r) -> {
            ps.setInt(1, r.srNo());
            ps.setString(2, r.name());
            ps.setString(3, r.licenceNumber());
            ps.setString(4, encryptOrNull(r.primaryPhone(), InstitutionRegistrationService.PUBLIC_PHONE_CONTEXT));
            ps.setString(5, encryptOrNull(r.emergencyPhone(), InstitutionRegistrationService.EMERGENCY_PHONE_CONTEXT));
            ps.setString(6, r.address());
            ps.setBoolean(7, r.hasCoordinates());
            ps.setDouble(8, r.hasCoordinates() ? r.longitude() : 0.0);
            ps.setDouble(9, r.hasCoordinates() ? r.latitude() : 0.0);
            ps.setBoolean(10, r.hasCoordinates());
            ps.setString(11, r.state());
            ps.setString(12, r.district());
            ps.setString(13, r.city());
            ps.setString(14, r.pincode());
            ps.setString(15, r.category());
            ps.setString(16, r.bloodComponentAvailable());
            ps.setString(17, r.apheresis());
            ps.setString(18, r.serviceTime());
            ps.setString(19, r.contactNo());
            ps.setString(20, r.helpline());
            ps.setString(21, r.fax());
            ps.setString(22, r.website());
            ps.setString(23, r.publicEmail());
            ps.setString(24, r.nodalOfficer());
            ps.setString(25, r.nodalOfficerContact());
            ps.setString(26, r.nodalOfficerMobile());
            ps.setString(27, r.nodalOfficerEmail());
            ps.setString(28, r.nodalOfficerQualification());
            ps.setString(29, r.licenseObtainedDate());
            ps.setString(30, r.licenseRenewalDate());
        }));
    }

    private String encryptOrNull(String value, String context) {
        return value == null ? null : crypto.encrypt(value, context);
    }

    private static byte[] loadCsvBytes() throws IOException {
        for (Path candidate : List.of(Path.of("blood-banks.csv"), Path.of("../blood-banks.csv"))) {
            if (Files.isRegularFile(candidate)) {
                return Files.readAllBytes(candidate);
            }
        }
        ClassPathResource cp = new ClassPathResource("seed/blood-banks.csv");
        if (cp.exists()) {
            try (InputStream in = cp.getInputStream()) {
                return in.readAllBytes();
            }
        }
        return null;
    }
}
