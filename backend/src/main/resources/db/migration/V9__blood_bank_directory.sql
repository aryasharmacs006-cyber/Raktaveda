-- Stage 9: Full real-world blood bank directory fields (e.g. blood-banks.csv).
-- Supports both geocoded institutions and directory-only listings without coordinates,
-- plus rich operational, clinical, nodal-officer, and licensing metadata.

ALTER TABLE institutions ALTER COLUMN location DROP NOT NULL;
ALTER TABLE institutions ALTER COLUMN public_phone_enc DROP NOT NULL;
ALTER TABLE institutions ALTER COLUMN emergency_phone_enc DROP NOT NULL;

-- Registered institutions still enforce unique licence numbers, while official directory CSVs
-- may contain missing/unlisted or shared branch licences.
DROP INDEX IF EXISTS uq_institutions_licence;
CREATE UNIQUE INDEX uq_institutions_licence ON institutions (upper(licence_number)) WHERE source = 'REGISTERED';

ALTER TABLE institutions ADD COLUMN sr_no integer;
ALTER TABLE institutions ADD COLUMN state varchar(80);
ALTER TABLE institutions ADD COLUMN district varchar(80);
ALTER TABLE institutions ADD COLUMN city varchar(80);
ALTER TABLE institutions ADD COLUMN pincode varchar(16);
ALTER TABLE institutions ADD COLUMN category varchar(40);
ALTER TABLE institutions ADD COLUMN blood_component_available varchar(16);
ALTER TABLE institutions ADD COLUMN apheresis varchar(16);
ALTER TABLE institutions ADD COLUMN service_time varchar(120);
ALTER TABLE institutions ADD COLUMN contact_no varchar(150);
ALTER TABLE institutions ADD COLUMN helpline varchar(60);
ALTER TABLE institutions ADD COLUMN fax varchar(60);
ALTER TABLE institutions ADD COLUMN website varchar(200);
ALTER TABLE institutions ADD COLUMN public_email varchar(254);
ALTER TABLE institutions ADD COLUMN nodal_officer varchar(120);
ALTER TABLE institutions ADD COLUMN nodal_officer_contact varchar(120);
ALTER TABLE institutions ADD COLUMN nodal_officer_mobile varchar(80);
ALTER TABLE institutions ADD COLUMN nodal_officer_email varchar(254);
ALTER TABLE institutions ADD COLUMN nodal_officer_qualification varchar(120);
ALTER TABLE institutions ADD COLUMN license_obtained_date varchar(60);
ALTER TABLE institutions ADD COLUMN license_renewal_date varchar(120);
ALTER TABLE institutions ADD COLUMN has_coordinates boolean NOT NULL DEFAULT true;

CREATE UNIQUE INDEX uq_institutions_sr_no ON institutions (sr_no) WHERE sr_no IS NOT NULL;
CREATE INDEX idx_institutions_state ON institutions (lower(state));
CREATE INDEX idx_institutions_district ON institutions (lower(district));
CREATE INDEX idx_institutions_city ON institutions (lower(city));
CREATE INDEX idx_institutions_category ON institutions (category);
CREATE INDEX idx_institutions_status_coords ON institutions (status, has_coordinates);
