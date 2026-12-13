package com.bhagwat.scm.locationManager.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Whether a customer is in a community, as communityManager last said. A customer who left stays here with {@code active=false}: that record is what stops a join event
 * that arrives late (older than the leave) from putting them back.
 */
@Document(collection = "communityMemberships")
@CompoundIndex(name = "member_customer_idx", def = "{'customerId': 1, 'active': 1}")
public class CommunityMembership {
    @Id
    private String id;   // communityId|customerId
    private String communityId;
    private String customerId;
    private String role;
    private boolean active;
    /** Time of the newest event applied (epoch ms). */
    private long at;

    public static String idOf(String communityId, String customerId) { return communityId + "|" + customerId; }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getCommunityId() { return communityId; }
    public void setCommunityId(String communityId) { this.communityId = communityId; }
    public String getCustomerId() { return customerId; }
    public void setCustomerId(String customerId) { this.customerId = customerId; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public long getAt() { return at; }
    public void setAt(long at) { this.at = at; }
}
