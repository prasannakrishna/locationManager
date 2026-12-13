package com.bhagwat.scm.locationManager.service;

import com.bhagwat.scm.locationManager.dto.CustomerCommunityRequest;
import com.bhagwat.scm.locationManager.entity.Cluster;
import com.bhagwat.scm.locationManager.entity.CommunityClusterMapping;
import com.bhagwat.scm.locationManager.repository.ClusterRepository;
import com.bhagwat.scm.locationManager.repository.CommunityClusterMappingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CommunityClusterService {

    private final ClusterRepository clusterRepository;
    private final CommunityClusterMappingRepository mappingRepository;
    private final CommunityClusterIndexer indexer;
    private final ClusterLocator clusterLocator;

    /**
     * Adds a customer to a community's cluster mapping by hand (the customer is recorded as a member of the community, located at the given pin code, as of now), for
     * tooling and tests. The mapping is derived from what is recorded, so the customer stays there only while the community's and customerService's events agree.
     */
    public CommunityClusterMapping addCustomerToCommunityCluster(CustomerCommunityRequest request) {
        String pincode = request.getPincode();
        if (clusterLocator.clusterOf(pincode).isEmpty()) {
            throw new RuntimeException("No cluster found for pincode: " + pincode);
        }
        long now = System.currentTimeMillis();
        indexer.customerLocated(request.getCustomerId(), pincode, true, now);
        indexer.memberJoined(request.getCommunityId(), request.getCustomerId(), "MEMBER", now);
        return mappingRepository.findByCommunityId(request.getCommunityId()).stream()
                .filter(m -> m.getCustomerIds().contains(request.getCustomerId())).findFirst()
                .orElseThrow(() -> new RuntimeException("Customer " + request.getCustomerId() + " was not put in a cluster of community " + request.getCommunityId()));
    }

    /**
     * Returns all community-cluster mappings for a given community.
     */
    public List<CommunityClusterMapping> getMappingsForCommunity(String communityId) {
        return mappingRepository.findByCommunityId(communityId);
    }

    /**
     * Returns all clusters a community spans across (their full cluster info).
     */
    public List<Cluster> getClustersForCommunity(String communityId) {
        List<CommunityClusterMapping> mappings = mappingRepository.findByCommunityId(communityId);
        List<String> clusterNames = mappings.stream()
                .map(CommunityClusterMapping::getClusterName)
                .toList();
        return clusterRepository.findByClusterNameIn(clusterNames);
    }
}
