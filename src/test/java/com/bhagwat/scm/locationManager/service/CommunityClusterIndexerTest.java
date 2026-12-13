package com.bhagwat.scm.locationManager.service;

import com.bhagwat.scm.locationManager.entity.CustomerGeo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** The mapping is what the rule says, whatever order, however many times, and whatever was missed: members of a community under the cluster of their primary address. */
class CommunityClusterIndexerTest {
    InMemoryClusterStore store;
    Set<String> knownPins;
    CommunityClusterIndexer indexer;

    @BeforeEach
    void setUp() {
        store = new InMemoryClusterStore();
        knownPins = new HashSet<>(List.of("560056", "560040", "570001", "581401"));
        ClusterLocator locator = pin -> knownPins.contains(pin) ? Optional.of(pin.substring(0, 3)) : Optional.empty();
        indexer = new CommunityClusterIndexer(store, locator);
    }

    private static Set<String> set(String... s) { return new TreeSet<>(List.of(s)); }

    @Test
    void aCustomerWhoJoinsIsMappedUnderTheClusterOfThePrimaryAddress() {
        indexer.customerLocated("c1", "560056", true, 10);
        indexer.memberJoined("A", "c1", "MEMBER", 20);
        indexer.memberJoined("B", "c1", "MEMBER", 21);
        assertEquals(Map.of("A@560", set("c1"), "B@560", set("c1")), store.mapping());
    }

    @Test
    void theOrderOfTheTwoKindsOfEventDoesNotMatter() {
        indexer.memberJoined("A", "c1", "MEMBER", 20);
        assertTrue(store.mapping().isEmpty(), "nothing is known of where the customer is");
        indexer.customerLocated("c1", "560056", true, 10);
        assertEquals(Map.of("A@560", set("c1")), store.mapping());
    }

    @Test
    void customersOfOneCommunityInDifferentClustersAreGroupedPerCluster() {
        indexer.customerLocated("c1", "560056", true, 1); indexer.customerLocated("c2", "560040", true, 1); indexer.customerLocated("c3", "570001", true, 1);
        for (String c : List.of("c1", "c2", "c3")) indexer.memberJoined("A", c, "MEMBER", 5);
        assertEquals(Map.of("A@560", set("c1", "c2"), "A@570", set("c3")), store.mapping());
    }

    @Test
    void leavingTakesTheCustomerOutAndAnEmptyMappingDisappears() {
        indexer.customerLocated("c1", "560056", true, 1); indexer.customerLocated("c2", "560040", true, 1);
        indexer.memberJoined("A", "c1", "MEMBER", 5); indexer.memberJoined("A", "c2", "MEMBER", 5); indexer.memberJoined("B", "c1", "MEMBER", 5);
        indexer.memberLeft("A", "c1", 9);
        assertEquals(Map.of("A@560", set("c2"), "B@560", set("c1")), store.mapping());
        indexer.memberLeft("A", "c2", 9);
        assertEquals(Map.of("B@560", set("c1")), store.mapping());
    }

    @Test
    void aJoinThatArrivesAfterANewerLeaveDoesNotBringTheCustomerBack() {
        indexer.customerLocated("c1", "560056", true, 1);
        indexer.memberLeft("A", "c1", 50);
        indexer.memberJoined("A", "c1", "MEMBER", 40);   // older than the leave, delivered late
        assertTrue(store.mapping().isEmpty());
        indexer.memberJoined("A", "c1", "MEMBER", 60);   // really joined again afterwards
        assertEquals(Map.of("A@560", set("c1")), store.mapping());
    }

    @Test
    void movingToAnotherClusterMovesTheCustomerInEveryCommunity() {
        indexer.customerLocated("c1", "560056", true, 1);
        indexer.memberJoined("A", "c1", "MEMBER", 5); indexer.memberJoined("B", "c1", "MODERATOR", 5);
        indexer.customerLocated("c1", "570001", true, 10);
        assertEquals(Map.of("A@570", set("c1"), "B@570", set("c1")), store.mapping());
    }

    @Test
    void aCommunityCreatedByACustomerIsMappedAtOnceThroughItsFirstModerator() {
        indexer.customerLocated("c1", "581401", true, 1);
        indexer.memberJoined("NEW", "c1", "MODERATOR", 7);
        assertEquals(Map.of("NEW@581", set("c1")), store.mapping());
    }

    @Test
    void aPinCodeWithNoClusterOrNoPrimaryAddressOrNoAddressPutsNobodyInAnyCluster() {
        indexer.memberJoined("A", "c1", "MEMBER", 5); indexer.memberJoined("A", "c2", "MEMBER", 5); indexer.memberJoined("A", "c3", "MEMBER", 5);
        indexer.customerLocated("c1", "999999", true, 1);
        indexer.customerLocated("c2", null, true, 1);
        indexer.customerLocated("c3", null, false, 1);
        assertTrue(store.mapping().isEmpty());
        assertEquals(CustomerGeo.UNMAPPED_PIN, store.geos.get("c1").getStatus());
        assertEquals(CustomerGeo.NO_PRIMARY_ADDRESS, store.geos.get("c2").getStatus());
        assertEquals(CustomerGeo.NO_ADDRESS, store.geos.get("c3").getStatus());
    }

    @Test
    void aPinCodeThatLaterGetsAClusterIsPickedUpByReconcileAll() {
        indexer.memberJoined("A", "c1", "MEMBER", 5);
        indexer.customerLocated("c1", "560099", true, 1);
        assertTrue(store.mapping().isEmpty());
        knownPins.add("560099");
        Map<String, Object> r = indexer.reconcileAll();
        assertEquals(1, r.get("pinCodesNowResolved"));
        assertEquals(Map.of("A@560", set("c1")), store.mapping());
    }

    @Test
    void aDeletedCustomerLeavesEveryMapping() {
        indexer.customerLocated("c1", "560056", true, 1);
        indexer.memberJoined("A", "c1", "MEMBER", 5); indexer.memberJoined("B", "c1", "MEMBER", 5);
        indexer.customerDeleted("c1", 20);
        assertTrue(store.mapping().isEmpty());
        indexer.customerLocated("c1", "560056", true, 10);   // an older update arriving late does not bring them back
        assertTrue(store.mapping().isEmpty());
    }

    @Test
    void repeatingEveryEventChangesNothing() {
        for (int i = 0; i < 3; i++) {
            indexer.customerLocated("c1", "560056", true, 1);
            indexer.memberJoined("A", "c1", "MEMBER", 5);
        }
        assertEquals(Map.of("A@560", set("c1")), store.mapping());
        assertEquals(1, store.links.size());
    }

    @Test
    void reconcileAllRepairsAMappingThatDriftedAndSaysSo() {
        indexer.customerLocated("c1", "560056", true, 1);
        indexer.memberJoined("A", "c1", "MEMBER", 5);
        store.links.clear();                                                        // something lost the link
        store.links.add(new CommunityClusterStore.Link("Z", "570", "ghost"));       // and something added one nobody asked for
        assertFalse((Boolean) indexer.report().summary().get("inSync"));
        Map<String, Object> r = indexer.reconcileAll();
        assertEquals(1, r.get("missingBefore"));
        assertEquals(1, r.get("extraBefore"));
        assertEquals(Map.of("A@560", set("c1")), store.mapping());
        assertTrue((Boolean) indexer.report().summary().get("inSync"));
    }

    @Test
    void aChangeThatLandsWhileACustomerIsBeingReconciledIsNotLost() {
        indexer.customerLocated("c1", "560056", true, 1);
        indexer.memberJoined("A", "c1", "MEMBER", 5);
        // while the join of B is being reconciled, the customer leaves A (another consumer, another topic)
        boolean[] done = {false};
        store.beforeLinksOf = () -> { if (!done[0]) { done[0] = true; store.putMembership("A", "c1", null, false, 9); } };
        indexer.memberJoined("B", "c1", "MEMBER", 8);
        store.beforeLinksOf = () -> { };
        assertEquals(Map.of("B@560", set("c1")), store.mapping());
    }
}
