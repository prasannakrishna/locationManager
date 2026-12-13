package com.bhagwat.scm.locationManager.service;

import com.bhagwat.scm.locationManager.entity.CommunityClusterMapping;
import com.bhagwat.scm.locationManager.entity.CommunityMembership;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Makes sure the unique index on (community, cluster) exists (the mapping is created with upserts that rely on it, and Spring Data does not create it unless asked to), and
 * runs {@link CommunityClusterIndexer#reconcileAll()} on a schedule as the safety net.
 */
@Configuration
@EnableScheduling
public class CommunityClusterSetup {
    private static final Logger log = LoggerFactory.getLogger(CommunityClusterSetup.class);
    private final MongoTemplate mongo;
    private final CommunityClusterIndexer indexer;
    private final boolean reconcileEnabled;

    public CommunityClusterSetup(MongoTemplate mongo, CommunityClusterIndexer indexer, @Value("${location.community-cluster.reconcile.enabled:true}") boolean reconcileEnabled) {
        this.mongo = mongo;
        this.indexer = indexer;
        this.reconcileEnabled = reconcileEnabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void ensureIndexes() {
        mongo.indexOps(CommunityClusterMapping.class).ensureIndex(new Index().on("communityId", Sort.Direction.ASC).on("clusterName", Sort.Direction.ASC).unique().named("community_cluster_idx"));
        mongo.indexOps(CommunityClusterMapping.class).ensureIndex(new Index().on("customerIds", Sort.Direction.ASC).named("mapping_customer_idx"));
        mongo.indexOps(CommunityMembership.class).ensureIndex(new Index().on("customerId", Sort.Direction.ASC).on("active", Sort.Direction.ASC).named("member_customer_idx"));
    }

    @Scheduled(cron = "${location.community-cluster.reconcile.cron:0 30 3 * * *}")
    public void nightlyReconcile() {
        if (!reconcileEnabled) return;
        try { indexer.reconcileAll(); } catch (RuntimeException e) { log.warn("Nightly community cluster reconcile failed: {}", e.getMessage()); }
    }
}
