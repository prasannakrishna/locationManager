package com.bhagwat.scm.locationManager.service;

import com.bhagwat.scm.locationManager.entity.CommunityMembership;
import com.bhagwat.scm.locationManager.entity.CustomerGeo;
import java.util.*;
import java.util.stream.Collectors;

/** The same rules as the Mongo store (stale events ignored, rev bumped, empty mappings removed), in memory, for tests. */
class InMemoryClusterStore implements CommunityClusterStore {
    final Map<String, CustomerGeo> geos = new LinkedHashMap<>();
    final Map<String, CommunityMembership> members = new LinkedHashMap<>();
    final Set<Link> links = new LinkedHashSet<>();
    Runnable beforeLinksOf = () -> { };

    @Override public boolean putLocation(String customerId, String pincode, String clusterName, String status, long at) {
        CustomerGeo g = geos.get(customerId);
        if (g != null && g.getLocationAt() > at) return false;
        if (g == null) { g = new CustomerGeo(); g.setCustomerId(customerId); geos.put(customerId, g); }
        g.setPincode(pincode); g.setClusterName(clusterName); g.setStatus(status); g.setLocationAt(at); g.setRev(g.getRev() + 1);
        return true;
    }
    @Override public boolean putMembership(String communityId, String customerId, String role, boolean active, long at) {
        String id = CommunityMembership.idOf(communityId, customerId);
        CommunityMembership m = members.get(id);
        if (m != null && m.getAt() > at) return false;
        if (m == null) { m = new CommunityMembership(); m.setId(id); members.put(id, m); }
        m.setCommunityId(communityId); m.setCustomerId(customerId); m.setRole(role); m.setActive(active); m.setAt(at);
        CustomerGeo g = geos.computeIfAbsent(customerId, k -> { CustomerGeo n = new CustomerGeo(); n.setCustomerId(k); n.setStatus(CustomerGeo.UNKNOWN); return n; });
        g.setRev(g.getRev() + 1);
        return true;
    }
    @Override public Optional<CustomerGeo> geo(String customerId) { return Optional.ofNullable(geos.get(customerId)); }
    @Override public List<CustomerGeo> allGeos() { return new ArrayList<>(geos.values()); }
    @Override public List<CommunityMembership> activeMemberships(String customerId) {
        return members.values().stream().filter(m -> m.isActive() && m.getCustomerId().equals(customerId)).collect(Collectors.toList());
    }
    @Override public List<CommunityMembership> allActiveMemberships() { return members.values().stream().filter(CommunityMembership::isActive).collect(Collectors.toList()); }
    @Override public Set<Link> linksOf(String customerId) {
        beforeLinksOf.run();
        return links.stream().filter(l -> l.customerId().equals(customerId)).collect(Collectors.toSet());
    }
    @Override public Set<Link> allLinks() { return new HashSet<>(links); }
    @Override public void link(Link link) { links.add(link); }
    @Override public void unlink(Link link) { links.remove(link); }

    /** The mapping as the API shows it: (community, cluster) -> customers. */
    Map<String, Set<String>> mapping() {
        Map<String, Set<String>> m = new TreeMap<>();
        for (Link l : links) m.computeIfAbsent(l.communityId() + "@" + l.clusterName(), k -> new TreeSet<>()).add(l.customerId());
        return m;
    }
}
