package com.bhagwat.scm.locationManager.service;

import com.bhagwat.scm.locationManager.entity.Cluster;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;
import java.util.Optional;

/** The cluster whose name is the pin code's first three digits and which lists that pin code. */
@Component
public class MongoClusterLocator implements ClusterLocator {
    private final MongoTemplate mongo;

    public MongoClusterLocator(MongoTemplate mongo) { this.mongo = mongo; }

    @Override
    public Optional<String> clusterOf(String pincode) {
        if (pincode == null || !pincode.matches("\\d{6}")) return Optional.empty();
        Cluster c = mongo.findOne(new Query(Criteria.where("clusterName").is(pincode.substring(0, 3)).and("pincodes." + pincode).exists(true)), Cluster.class);
        return Optional.ofNullable(c).map(Cluster::getClusterName);
    }
}
