package com.bhagwat.scm.locationManager.kafka;

import com.bhagwat.scm.locationManager.service.CommunityClusterIndexer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * Reads the two streams the community-cluster mapping follows and hands each event to {@link CommunityClusterIndexer}:
 * {@code community.membership.changed} (communityManager: USER_JOINED_COMMUNITY, USER_LEFT_COMMUNITY) and {@code customer-events} (customerService: CUSTOMER_CREATED, CUSTOMER_UPDATED,
 * CUSTOMER_DELETED, each with the customer's addresses). An event that cannot be understood throws IllegalArgumentException, which sends it to the dead-letter topic.
 */
@Component
public class CommunityClusterEvents {
    private static final Logger log = LoggerFactory.getLogger(CommunityClusterEvents.class);
    private final CommunityClusterIndexer indexer;
    private final ObjectMapper mapper = new ObjectMapper();

    public CommunityClusterEvents(CommunityClusterIndexer indexer) { this.indexer = indexer; }

    @KafkaListener(topics = "community.membership.changed", groupId = "${location.kafka.group-id:location-manager}")
    public void onMembership(String message) {
        JsonNode event = parse(message);
        JsonNode p = event.path("payload");
        String type = text(event, "eventType"), communityId = text(p, "communityId"), customerId = text(p, "customerId");
        if (communityId == null || customerId == null) throw new IllegalArgumentException("Membership event without communityId/customerId: " + type);
        long at = p.path("occurredAt").asLong(timestampOf(event));
        switch (String.valueOf(type)) {
            case "USER_JOINED_COMMUNITY" -> indexer.memberJoined(communityId, customerId, text(p, "role"), at);
            case "USER_LEFT_COMMUNITY" -> indexer.memberLeft(communityId, customerId, at);
            default -> log.debug("Ignored membership event {}", type);
        }
    }

    @KafkaListener(topics = "customer-events", groupId = "${location.kafka.group-id:location-manager}")
    public void onCustomer(String message) {
        JsonNode event = parse(message);
        String type = text(event, "eventType");
        if (!"CUSTOMER_CREATED".equals(type) && !"CUSTOMER_UPDATED".equals(type) && !"CUSTOMER_DELETED".equals(type)) return;
        JsonNode body = event.path("payload");
        JsonNode customer = body.path("customerPayload");
        String customerId = text(customer, "id");
        if (customerId == null) customerId = text(body, "customerId");
        if (customerId == null) throw new IllegalArgumentException("Customer event without a customer id: " + type);
        long at = timestampOf(event);
        if ("CUSTOMER_DELETED".equals(type)) { indexer.customerDeleted(customerId, at); return; }
        JsonNode addresses = customer.path("addresses");
        String primaryPin = null;
        for (JsonNode a : addresses) {
            if (a.path("primaryAddress").asBoolean(false) || a.path("isPrimaryAddress").asBoolean(false)) { primaryPin = text(a, "pincode"); break; }
        }
        indexer.customerLocated(customerId, primaryPin, addresses.isArray() && addresses.size() > 0, at);
    }

    private JsonNode parse(String message) {
        try {
            JsonNode n = mapper.readTree(message);
            if (n == null || !n.isObject()) throw new IllegalArgumentException("Event is not a JSON object");
            return n;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalArgumentException("Event is not JSON: " + e.getOriginalMessage(), e);
        }
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isMissingNode() || v.isNull() || v.asText().isBlank() ? null : v.asText();
    }

    /** When the event happened: the envelope's timestamp, else now. */
    private static long timestampOf(JsonNode event) {
        String ts = text(event, "timestamp");
        if (ts != null) {
            try { return Instant.parse(ts).toEpochMilli(); } catch (DateTimeParseException ignored) { }
        }
        return System.currentTimeMillis();
    }
}
