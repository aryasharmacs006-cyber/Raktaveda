package com.raktaveda.search;

import java.util.List;
import java.util.Map;

public final class SearchDtos {

    private SearchDtos() {
    }

    /**
     * One hospital or blood bank for map pins, directory cards, and full detail views.
     * distanceKm is rounded to 0.1 km when a reference coordinate is supplied.
     */
    public record NearbyInstitution(
            String id,
            String name,
            String type,
            String address,
            String publicPhone,
            Double latitude,
            Double longitude,
            Double distanceKm,
            Integer srNo,
            String state,
            String district,
            String city,
            String pincode,
            String category,
            String bloodComponentAvailable,
            String apheresis,
            String serviceTime,
            String contactNo,
            String helpline,
            String fax,
            String publicEmail,
            String website,
            String licenceNumber,
            String nodalOfficer,
            String nodalOfficerContact,
            String nodalOfficerMobile,
            String nodalOfficerEmail,
            String nodalOfficerQualification,
            String licenseObtainedDate,
            String licenseRenewalDate,
            boolean canChat,
            boolean hasCoordinates
    ) {
    }

    public record DirectoryPage(
            List<NearbyInstitution> items,
            long total,
            int page,
            int size,
            int totalPages
    ) {
    }

    public record StateCount(String state, long count) {
    }

    public record CategoryCount(String category, long count) {
    }

    public record DirectoryFilters(
            long totalInstitutions,
            long withCoordinates,
            long open24x7,
            long withComponents,
            long withApheresis,
            List<StateCount> states,
            List<CategoryCount> categories,
            Map<String, List<String>> districtsByState
    ) {
    }
}
