package com.raktaveda.dataimport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.raktaveda.dataimport.BloodBankCsvCatalog.BloodBankRecord;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class BloodBankCsvCatalogTest {

    @Test
    void parsesRealBloodBanksDatasetCleanly() throws IOException {
        byte[] bytes;
        try (InputStream in = new ClassPathResource("seed/blood-banks.csv").getInputStream()) {
            bytes = in.readAllBytes();
        }
        List<BloodBankRecord> records = BloodBankCsvCatalog.parse(bytes);
        assertEquals(2823, records.size());

        BloodBankRecord first = records.get(0);
        assertEquals(1, first.srNo());
        assertEquals("G.B. Pant Hospital Blood bank", first.name());
        assertEquals("Andaman And Nicobar Islands", first.state());
        assertEquals("Government", first.category());
        assertEquals("YES", first.bloodComponentAvailable());
        assertEquals("NO", first.apheresis());
        assertEquals("+919434266561", first.primaryPhone());
        assertTrue(first.hasCoordinates());
    }

    @Test
    void handlesCp1252EntitiesMissingLicenceAndInvalidCoords() {
        String csv = """
                Sr No, Blood Bank Name, State, District, City, Address,Pincode, Contact No, Mobile, Helpline, Fax, Email, Website, Nodal Officer , Contact Nodal Officer, Mobile Nodal Officer, Email Nodal Officer, Qualification Nodal Officer, Category, Blood Component Available, Apheresis, Service Time, License #, Date License Obtained, Date of Renewal, Latitude, Longitude
                10,Deepak Foundation&#39;s Blood Bank \u2013 City,Maharashtra,MUMBAI,Mumbai,"Line 1
                Line 2",400001,022 24112233,NA,1910,N/A,info@example.org,example.org,Dr. Rao,022 24112233,NA,rao@example.org,MD,Charity,YES,2,24X7,N/A,01.01.2020,01.01.2025,0.0,0.0
                11,Copy Paste Coords Bank,Gujarat,KUTCH,Bhuj,Main Rd,370001,NA,9876543210,NA,NA,NA,,Dr. Shah,,9876543210,,,Private,NO,NO,9am-5pm,LIC-11,,,23.240587,23.240587
                """;
        List<BloodBankRecord> rows = BloodBankCsvCatalog.parse(csv.getBytes(Charset.forName("windows-1252")));
        assertEquals(2, rows.size());

        BloodBankRecord r1 = rows.get(0);
        assertTrue(r1.name().contains("Deepak Foundation's"));
        assertEquals("Line 1, Line 2", r1.address());
        assertEquals("https://example.org", r1.website());
        assertNull(r1.apheresis()); // "2" normalized to unspecified (null)
        assertEquals("UNLISTED-10", r1.licenceNumber());
        assertEquals("02224112233", r1.primaryPhone());
        assertFalse(r1.hasCoordinates());

        BloodBankRecord r2 = rows.get(1);
        assertEquals("+919876543210", r2.primaryPhone());
        assertFalse(r2.hasCoordinates()); // lat == lon rejected
    }
}
