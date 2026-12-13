package com.bhagwat.scm.locationManager.service;

import com.bhagwat.scm.locationManager.entity.CommunityMembership;
import com.bhagwat.scm.locationManager.entity.CustomerGeo;
import com.bhagwat.scm.locationManager.service.CommunityClusterStore.Link;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Keeps the community-cluster mapping right as customers join and leave communities, create them, and change address.
 *
 * Two things are recorded as the events arrive (where each customer is, who is in which community) and the mapping (community, cluster) -> customers is always
 * derived from those two, never edited directly: a customer is in the mapping of every community they are an active member of, under the cluster of their primary
 * address. After any change to a customer the whole customer is reconciled to that rule, so a missed, repeated or reordered event cannot leave the mapping wrong:
 * the next event for the customer, or {@link #reconcileAll()}, puts it right. An event older than what was already applied is ignored.
 */
@Service
public class CommunityClusterIndexer {
    private static final Logger log = LoggerFactory.getLogger(CommunityClusterIndexer.class);
    private static final int MAX_PASSES = 5;

    private final CommunityClusterStore store;
    private final ClusterLocator locator;

    public CommunityClusterIndexer(CommunityClusterStore store, ClusterLocator locator) {
        this.store = store;
        this.locator = locator;
    }

    // ── events ───────────────────────────────────────────────────────────

    /** The customer joined the community, created it, or changed role in it. */
    public void memberJoined(String communityId, String customerId, String role, long at) {
        if (store.putMembership(communityId, customerId, role, true, at)) reconcile(customerId);
        else log.debug("Ignored a join of {} to {}: a newer event was already applied", customerId, communityId);
    }

    /** The customer left the community. */
    public void memberLeft(String communityId, String customerId, long at) {
        if (store.putMembership(communityId, customerId, null, false, at)) reconcile(customerId);
        else log.debug("Ignored a leave of {} from {}: a newer event was already applied", customerId, communityId);
    }

    /**
     * Where the customer is now: the pin code of the primary address ({@code null} when there is none). {@code hasAddress} tells apart a customer with no address at all from
     * one whose addresses have no primary one; neither is put in a cluster.
     */
    public void customerLocated(String customerId, String primaryPincode, boolean hasAddress, long at) {
        String cluster = null, status;
        if (primaryPincode == null || primaryPincode.isBlank()) {
            status = hasAddress ? CustomerGeo.NO_PRIMARY_ADDRESS : CustomerGeo.NO_ADDRESS;
            primaryPincode = null;
        } else {
            cluster = locator.clusterOf(primaryPincode.trim()).orElse(null);
            status = cluster != null ? CustomerGeo.MAPPED : CustomerGeo.UNMAPPED_PIN;
        }
        if (store.putLocation(customerId, primaryPincode, cluster, status, at)) reconcile(customerId);
        else log.debug("Ignored the location of {}: a newer event was already applied", customerId);
    }

    /** The customer no longer exists: they leave every mapping. */
    public void customerDeleted(String customerId, long at) {
        if (store.putLocation(customerId, null, null, CustomerGeo.DELETED, at)) reconcile(customerId);
    }

    // ── the rule ─────────────────────────────────────────────────────────

    /**
     * Makes the mapping hold exactly what the rule says for this customer. If the customer's location or memberships change while this runs (their rev moves), it
     * goes round again with the new facts, so the last word is always the newest facts.
     */
    public void reconcile(String customerId) {
        for (int pass = 1; pass <= MAX_PASSES; pass++) {
            CustomerGeo geo = store.geo(customerId).orElse(null);
            long rev = geo == null ? 0 : geo.getRev();
            Set<Link> desired = new HashSet<>();
            if (geo != null && CustomerGeo.MAPPED.equals(geo.getStatus()) && geo.getClusterName() != null) {
                for (CommunityMembership m : store.activeMemberships(customerId)) desired.add(new Link(m.getCommunityId(), geo.getClusterName(), customerId));
            }
            Set<Link> current = store.linksOf(customerId);
            for (Link l : current) if (!desired.contains(l)) store.unlink(l);
            for (Link l : desired) if (!current.contains(l)) store.link(l);
            long after = store.geo(customerId).map(CustomerGeo::getRev).orElse(0L);
            if (after == rev) return;
        }
        log.warn("Customer {} kept changing while its community clusters were being worked out; the next event or reconcile-all settles it", customerId);
    }

    // ── safety net ───────────────────────────────────────────────────────

    /**
     * Customers whose pin code had no cluster when it arrived are looked up again (clusters may have been loaded since), then every customer the index knows of, and every
     * customer found in the mapping, is reconciled to the rule. Safe to run any time, also while events are arriving.
     */
    public Map<String, Object> reconcileAll() {
        int resolved = 0;
        for (CustomerGeo g : store.allGeos()) {
            if (CustomerGeo.UNMAPPED_PIN.equals(g.getStatus()) && g.getPincode() != null && locator.clusterOf(g.getPincode()).isPresent()) {
                customerLocated(g.getCustomerId(), g.getPincode(), true, g.getLocationAt());
                resolved++;
            }
        }
        Set<String> customers = new LinkedHashSet<>();
        store.allGeos().forEach(g -> customers.add(g.getCustomerId()));
        store.allLinks().forEach(l -> customers.add(l.customerId()));
        Report before = report();
        customers.forEach(this::reconcile);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customersChecked", customers.size());
        out.put("pinCodesNowResolved", resolved);
        out.put("missingBefore", before.missing().size());
        out.put("extraBefore", before.extra().size());
        out.put("after", report().summary());
        log.info("Community cluster reconcile: {}", out);
        return out;
    }

    /** What the mapping should hold against what it holds. Reads only. */
    public Report report() {
        Map<String, CustomerGeo> geos = new LinkedHashMap<>();
        store.allGeos().forEach(g -> geos.put(g.getCustomerId(), g));
        Set<Link> expected = new HashSet<>();
        for (CommunityMembership m : store.allActiveMemberships()) {
            CustomerGeo g = geos.get(m.getCustomerId());
            if (g != null && CustomerGeo.MAPPED.equals(g.getStatus()) && g.getClusterName() != null) expected.add(new Link(m.getCommunityId(), g.getClusterName(), m.getCustomerId()));
        }
        Set<Link> actual = store.allLinks();
        Set<Link> missing = new HashSet<>(expected); missing.removeAll(actual);
        Set<Link> extra = new HashSet<>(actual); extra.removeAll(expected);
        Map<String, Integer> byStatus = new TreeMap<>();
        geos.values().forEach(g -> byStatus.merge(g.getStatus() == null ? CustomerGeo.UNKNOWN : g.getStatus(), 1, Integer::sum));
        return new Report(expected.size(), actual.size(), missing, extra, byStatus);
    }

    /** {@code missing}: links the rule wants that are not in the mapping. {@code extra}: links in the mapping the rule does not want. */
    public record Report(int expected, int actual, Set<Link> missing, Set<Link> extra, Map<String, Integer> customersByStatus) {
        public Map<String, Object> summary() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("expectedLinks", expected);
            m.put("actualLinks", actual);
            m.put("missing", missing.size());
            m.put("extra", extra.size());
            m.put("customersByStatus", customersByStatus);
            m.put("inSync", missing.isEmpty() && extra.isEmpty());
            return m;
        }
    }
}
