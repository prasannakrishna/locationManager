package com.bhagwat.scm.locationManager.service;

import com.bhagwat.scm.locationManager.entity.CommunityMembership;
import com.bhagwat.scm.locationManager.entity.CustomerGeo;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What the community-cluster index keeps: where each customer is, who is in which community, and the mapping (community, cluster) -> customers that is derived from them.
 * Every method is one atomic step on its own, so two consumers working on the same customer cannot overwrite each other's half-done change.
 */
public interface CommunityClusterStore {
    /** One customer in one community that lies in one cluster: a member of the mapping. */
    record Link(String communityId, String clusterName, String customerId) { }

    /** Records where the customer is, unless an event newer than {@code at} was already applied. Bumps the customer's rev. @return false when the event was stale */
    boolean putLocation(String customerId, String pincode, String clusterName, String status, long at);

    /** Records that the customer is (or is no longer) in the community, unless a newer event was already applied. Bumps the customer's rev. @return false when stale */
    boolean putMembership(String communityId, String customerId, String role, boolean active, long at);

    Optional<CustomerGeo> geo(String customerId);

    List<CustomerGeo> allGeos();

    /** The communities the customer is in now. */
    List<CommunityMembership> activeMemberships(String customerId);

    List<CommunityMembership> allActiveMemberships();

    /** Every (community, cluster) the customer is currently in the mapping of. */
    Set<Link> linksOf(String customerId);

    Set<Link> allLinks();

    /** Adds the customer to the mapping of (community, cluster), creating it when it does not exist. Adding twice changes nothing. */
    void link(Link link);

    /** Takes the customer out of the mapping and removes the mapping when it is left with nobody. Removing twice changes nothing. */
    void unlink(Link link);
}
