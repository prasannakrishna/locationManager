package com.bhagwat.scm.locationManager.service;

import com.bhagwat.scm.locationManager.entity.CommunityClusterMapping;
import com.bhagwat.scm.locationManager.entity.CommunityMembership;
import com.bhagwat.scm.locationManager.entity.CustomerGeo;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * MongoDB store. Each change is one atomic update ($set/$inc/$addToSet/$pull with the staleness test in the filter), never read-modify-write, so concurrent
 * consumers cannot lose each other's changes. A stale event is recognised by the filter not matching an existing document: the upsert then tries to insert a second
 * document with the same _id and Mongo refuses with a duplicate key.
 */
@Component
public class MongoCommunityClusterStore implements CommunityClusterStore {
    private final MongoTemplate mongo;

    public MongoCommunityClusterStore(MongoTemplate mongo) { this.mongo = mongo; }

    @Override
    public boolean putLocation(String customerId, String pincode, String clusterName, String status, long at) {
        Query q = new Query(Criteria.where("_id").is(customerId).and("locationAt").lte(at));
        Update u = new Update().set("pincode", pincode).set("clusterName", clusterName).set("status", status).set("locationAt", at).inc("rev", 1);
        try {
            mongo.upsert(q, u, CustomerGeo.class);
            return true;
        } catch (DuplicateKeyException stale) {
            return false;
        }
    }

    @Override
    public boolean putMembership(String communityId, String customerId, String role, boolean active, long at) {
        Query q = new Query(Criteria.where("_id").is(CommunityMembership.idOf(communityId, customerId)).and("at").lte(at));
        Update u = new Update().set("communityId", communityId).set("customerId", customerId).set("role", role).set("active", active).set("at", at);
        try {
            mongo.upsert(q, u, CommunityMembership.class);
        } catch (DuplicateKeyException stale) {
            return false;
        }
        // the customer's rev moves, so a reconciliation that is running for this customer notices and starts again
        mongo.upsert(new Query(Criteria.where("_id").is(customerId)), new Update().inc("rev", 1).setOnInsert("locationAt", 0L).setOnInsert("status", CustomerGeo.UNKNOWN), CustomerGeo.class);
        return true;
    }

    @Override
    public Optional<CustomerGeo> geo(String customerId) {
        return Optional.ofNullable(mongo.findById(customerId, CustomerGeo.class));
    }

    @Override
    public List<CustomerGeo> allGeos() {
        return mongo.findAll(CustomerGeo.class);
    }

    @Override
    public List<CommunityMembership> activeMemberships(String customerId) {
        return mongo.find(new Query(Criteria.where("customerId").is(customerId).and("active").is(true)), CommunityMembership.class);
    }

    @Override
    public List<CommunityMembership> allActiveMemberships() {
        return mongo.find(new Query(Criteria.where("active").is(true)), CommunityMembership.class);
    }

    @Override
    public Set<Link> linksOf(String customerId) {
        return links(new Query(Criteria.where("customerIds").is(customerId)), customerId);
    }

    @Override
    public Set<Link> allLinks() {
        return links(new Query(), null);
    }

    private Set<Link> links(Query q, String onlyCustomer) {
        Set<Link> out = new HashSet<>();
        for (CommunityClusterMapping m : mongo.find(q, CommunityClusterMapping.class)) {
            for (String c : m.getCustomerIds()) {
                if (onlyCustomer == null || onlyCustomer.equals(c)) out.add(new Link(m.getCommunityId(), m.getClusterName(), c));
            }
        }
        return out;
    }

    @Override
    public void link(Link l) {
        Query q = new Query(Criteria.where("communityId").is(l.communityId()).and("clusterName").is(l.clusterName()));
        try {
            mongo.upsert(q, new Update().addToSet("customerIds", l.customerId()), CommunityClusterMapping.class);
        } catch (DuplicateKeyException concurrentCreate) {
            // another consumer created the same (community, cluster) at the same moment: the unique index stopped the second insert, so add to the one that exists
            mongo.upsert(q, new Update().addToSet("customerIds", l.customerId()), CommunityClusterMapping.class);
        }
    }

    @Override
    public void unlink(Link l) {
        Query q = new Query(Criteria.where("communityId").is(l.communityId()).and("clusterName").is(l.clusterName()));
        mongo.updateFirst(q, new Update().pull("customerIds", l.customerId()), CommunityClusterMapping.class);
        // only when it is empty at this very moment: an add that came in between keeps it
        mongo.remove(new Query(Criteria.where("communityId").is(l.communityId()).and("clusterName").is(l.clusterName()).and("customerIds").size(0)), CommunityClusterMapping.class);
    }
}
