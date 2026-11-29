package com.raktaveda.search;

import com.raktaveda.search.SearchDtos.DirectoryFilters;
import com.raktaveda.search.SearchDtos.DirectoryPage;
import com.raktaveda.search.SearchDtos.NearbyInstitution;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public map and directory endpoints for VERIFIED hospitals and blood banks.
 * Rate-limited under /api/search (60/min).
 */
@RestController
@RequestMapping("/api/search")
public class NearbyInstitutionController {

    private final NearbyInstitutionService service;

    public NearbyInstitutionController(NearbyInstitutionService service) {
        this.service = service;
    }

    @GetMapping("/institutions/nearby")
    public List<NearbyInstitution> nearby(@RequestParam(required = false) Double lat,
                                          @RequestParam(required = false) Double lon,
                                          @RequestParam(required = false) Double radiusKm,
                                          @RequestParam(required = false) String type,
                                          @RequestParam(required = false) String category,
                                          @RequestParam(required = false) Boolean component,
                                          @RequestParam(required = false) Boolean apheresis,
                                          @RequestParam(required = false) Boolean open24x7,
                                          @RequestParam(required = false) String q,
                                          @RequestParam(required = false) Integer limit) {
        return service.find(lat, lon, radiusKm, type, category, component, apheresis, open24x7, q, limit);
    }

    @GetMapping("/institutions/directory")
    public DirectoryPage directory(@RequestParam(required = false) String q,
                                   @RequestParam(required = false) String state,
                                   @RequestParam(required = false) String district,
                                   @RequestParam(required = false) String city,
                                   @RequestParam(required = false) String category,
                                   @RequestParam(required = false) String type,
                                   @RequestParam(required = false) Boolean component,
                                   @RequestParam(required = false) Boolean apheresis,
                                   @RequestParam(required = false) Boolean open24x7,
                                   @RequestParam(required = false) Boolean hasCoordinates,
                                   @RequestParam(required = false) Double lat,
                                   @RequestParam(required = false) Double lon,
                                   @RequestParam(required = false) Integer page,
                                   @RequestParam(required = false) Integer size) {
        return service.directory(q, state, district, city, category, type, component, apheresis, open24x7,
                hasCoordinates, lat, lon, page, size);
    }

    @GetMapping("/institutions/filters")
    public DirectoryFilters filters() {
        return service.filters();
    }

    @GetMapping("/institutions/{id}")
    public NearbyInstitution byId(@PathVariable UUID id) {
        return service.getById(id);
    }
}
