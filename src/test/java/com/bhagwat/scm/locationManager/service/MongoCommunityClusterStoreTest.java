package com.bhagwat.scm.locationManager.service;

import com.bhagwat.scm.locationManager.entity.CommunityClusterMapping;
import com.bhagwat.scm.locationManager.entity.CustomerGeo;
import com.bhagwat.scm.locationManager.service.CommunityClusterStore.Link;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.junit.jupiter.api.*;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The Mongo store against a real MongoDB (skipped when none runs on localhost:27017), in a database of its own that is dropped afterwards. */
class MongoCommunityClusterStoreTest {
    static MongoClient client;
    static String db;
    MongoTemplate mongo;
    MongoCommunityClusterStore store;

    @BeforeAll
    static void connect() {
        try {
            client = MongoClients.create("mongodb://localhost:27017/?serverSelectionTimeoutMS=1500");
            client.listDatabaseNames().first();
        } catch (Exception e) { client = null; }
        assumeTrue(client != null, "no MongoDB on localhost:27017");
        db = "locationManager_test_" + UUID.randomUUID().toString().substring(0, 8);
    }

    @AfterAll
    static void drop() { if (client != null) { client.getDatabase(db).drop(); client.close(); } }

    @BeforeEach
    void setUp() {
        mongo = new MongoTemplate(client, db);
        mongo.dropCollection(CommunityClusterMapping.class);
        mongo.dropCollection(CustomerGeo.class);
        mongo.dropCollection(com.bhagwat.scm.locationManager.entity.CommunityMembership.class);
        mongo.indexOps(CommunityClusterMapping.class).ensureIndex(new Index().on("communityId", Sort.Direction.ASC).on("clusterName", Sort.Direction.ASC).unique());
        store = new MongoCommunityClusterStore(mongo);
    }

    @Test
    void anOlderLocationIsRefusedAndANewerOrEqualOneIsApplied() {
        assertTrue(store.putLocation("c1", "560056", "560", CustomerGeo.MAPPED, 100));
        assertFalse(store.putLocation("c1", "570001", "570", CustomerGeo.MAPPED, 50));
        assertEquals("560", store.geo("c1").get().getClusterName());
        assertTrue(store.putLocation("c1", "570001", "570", CustomerGeo.MAPPED, 100));
        assertEquals("570", store.geo("c1").get().getClusterName());
        assertEquals(2, store.geo("c1").get().getRev(), "every applied change moves the rev, a refused one does not");
    }

    @Test
    void anOlderMembershipEventIsRefusedAndAMembershipMovesTheCustomersRev() {
        assertTrue(store.putMembership("A", "c1", "MEMBER", true, 100));
        assertEquals(1, store.geo("c1").get().getRev());
        assertEquals(CustomerGeo.UNKNOWN, store.geo("c1").get().getStatus());
        assertFalse(store.putMembership("A", "c1", null, false, 90));
        assertEquals(1, store.activeMemberships("c1").size());
        assertEquals(1, store.geo("c1").get().getRev());
        assertTrue(store.putMembership("A", "c1", null, false, 110));
        assertTrue(store.activeMemberships("c1").isEmpty());
        assertTrue(store.allActiveMemberships().isEmpty(), "no active membership is left");
    }

    @Test
    void aLocationThatArrivesAfterTheMembershipsKeepsTheMembershipsRev() {
        store.putMembership("A", "c1", "MEMBER", true, 100);
        assertTrue(store.putLocation("c1", "560056", "560", CustomerGeo.MAPPED, 5));
        assertEquals(2, store.geo("c1").get().getRev());
        assertEquals("560", store.geo("c1").get().getClusterName());
    }

    @Test
    void linkingTwiceChangesNothingAndTheLastUnlinkRemovesTheMapping() {
        store.link(new Link("A", "560", "c1")); store.link(new Link("A", "560", "c1")); store.link(new Link("A", "560", "c2"));
        assertEquals(1, mongo.findAll(CommunityClusterMapping.class).size());
        assertEquals(2, mongo.findAll(CommunityClusterMapping.class).get(0).getCustomerIds().size());
        store.unlink(new Link("A", "560", "c1"));
        assertEquals(1, mongo.findAll(CommunityClusterMapping.class).size());
        store.unlink(new Link("A", "560", "c2")); store.unlink(new Link("A", "560", "c2"));
        assertTrue(mongo.findAll(CommunityClusterMapping.class).isEmpty());
    }

    @Test
    void manyCustomersLinkedAtOnceAllEndUpInOneMapping() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        java.util.List<Future<?>> fs = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            final String c = "c" + i;
            fs.add(pool.submit(() -> { go.await(); store.link(new Link("A", "560", c)); return null; }));
        }
        go.countDown();
        for (Future<?> f : fs) f.get(20, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(1, mongo.findAll(CommunityClusterMapping.class).size(), "one mapping, not one per racing writer");
        assertEquals(40, mongo.findAll(CommunityClusterMapping.class).get(0).getCustomerIds().size());
        assertEquals(40, store.allLinks().size());
        assertEquals(1, store.linksOf("c7").size());
    }
}
