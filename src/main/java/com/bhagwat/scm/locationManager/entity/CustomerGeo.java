package com.bhagwat.scm.locationManager.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Where a customer is, as customerService last said: the pin code of the primary address and the cluster it falls in. One document per customer.
 * {@code status} says why there is no cluster when there is none. {@code rev} goes up with every change to this customer's location or memberships: a
 * reconciliation that sees it move while it worked starts again.
 */
@Document(collection = "customerGeo")
public class CustomerGeo {
    public static final String MAPPED = "MAPPED", UNMAPPED_PIN = "UNMAPPED_PIN", NO_ADDRESS = "NO_ADDRESS", NO_PRIMARY_ADDRESS = "NO_PRIMARY_ADDRESS", DELETED = "DELETED",
            /** Known only from its memberships: customerService has not said anything about this customer yet. */ UNKNOWN = "UNKNOWN";

    @Id
    private String customerId;
    private String pincode;
    private String clusterName;
    private String status;
    /** Time of the newest location event applied (epoch ms). */
    private long locationAt;
    private long rev;

    public String getCustomerId() { return customerId; }
    public void setCustomerId(String customerId) { this.customerId = customerId; }
    public String getPincode() { return pincode; }
    public void setPincode(String pincode) { this.pincode = pincode; }
    public String getClusterName() { return clusterName; }
    public void setClusterName(String clusterName) { this.clusterName = clusterName; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public long getLocationAt() { return locationAt; }
    public void setLocationAt(long locationAt) { this.locationAt = locationAt; }
    public long getRev() { return rev; }
    public void setRev(long rev) { this.rev = rev; }
}
