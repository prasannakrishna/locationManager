package com.bhagwat.scm.locationManager.controller;

import com.bhagwat.scm.locationManager.dto.CustomerCommunityRequest;
import com.bhagwat.scm.locationManager.entity.Cluster;
import com.bhagwat.scm.locationManager.entity.CommunityClusterMapping;
import com.bhagwat.scm.locationManager.service.CommunityClusterService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/community-clusters")
@RequiredArgsConstructor
public class CommunityClusterController {

    private final CommunityClusterService communityClusterService;
    private final com.bhagwat.scm.locationManager.service.CommunityClusterIndexer indexer;
    private final com.bhagwat.scm.locationManager.service.CommunityClusterStore store;
    private final com.bhagwat.scm.locationManager.security.InternalKeyGuard internalKey;

    /**
     * Add a customer to their community's cluster mapping based on pincode.
     * POST /community-clusters/add-customer
     * Body: { "communityId": "...", "customerId": "...", "pincode": "560001" }
     */
    @PostMapping("/add-customer")
    public CommunityClusterMapping addCustomer(@RequestBody CustomerCommunityRequest request) {
        return communityClusterService.addCustomerToCommunityCluster(request);
    }

    /**
     * Get all cluster mappings a community spans.
     * GET /community-clusters/{communityId}/mappings
     */
    @GetMapping("/{communityId}/mappings")
    public List<CommunityClusterMapping> getMappings(@PathVariable String communityId) {
        return communityClusterService.getMappingsForCommunity(communityId);
    }

    /**
     * Get full cluster details for every cluster a community spans.
     * GET /community-clusters/{communityId}/clusters
     */
    @GetMapping("/{communityId}/clusters")
    public List<Cluster> getClusters(@PathVariable String communityId) {
        return communityClusterService.getClustersForCommunity(communityId);
    }

    /**
     * Where the customer is (pin code and cluster of the primary address, or why there is no cluster) and the communities they are in with the cluster each is mapped under.
     * GET /community-clusters/customer/{customerId}
     */
    @GetMapping("/customer/{customerId}")
    public java.util.Map<String, Object> customer(@PathVariable String customerId) {
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        var geo = store.geo(customerId).orElse(null);
        out.put("customerId", customerId);
        out.put("status", geo == null ? "UNKNOWN" : geo.getStatus());
        out.put("pincode", geo == null ? null : geo.getPincode());
        out.put("clusterName", geo == null ? null : geo.getClusterName());
        out.put("communities", store.activeMemberships(customerId).stream().map(m -> m.getCommunityId()).sorted().toList());
        out.put("mappedIn", store.linksOf(customerId).stream().map(l -> java.util.Map.of("communityId", l.communityId(), "clusterName", l.clusterName())).toList());
        return out;
    }

    /**
     * Whether the mapping holds what the recorded locations and memberships say it should. Reads only.
     * GET /community-clusters/verify
     */
    @GetMapping("/verify")
    public java.util.Map<String, Object> verify() {
        return indexer.report().summary();
    }

    /**
     * Puts every customer's mapping right from what is recorded, and looks up again the pin codes that had no cluster. Service key only; also runs every night.
     * POST /community-clusters/internal/reconcile
     */
    @PostMapping("/internal/reconcile")
    public java.util.Map<String, Object> reconcile(@RequestHeader(value = "X-Internal-Key", required = false) String key) {
        internalKey.require(key);
        return indexer.reconcileAll();
    }
}
