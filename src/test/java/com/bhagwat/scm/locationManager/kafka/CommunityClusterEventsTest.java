package com.bhagwat.scm.locationManager.kafka;

import com.bhagwat.scm.locationManager.service.CommunityClusterIndexer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The two event shapes as the services really send them are read into the right facts; what cannot be understood is refused (and so goes to the dead-letter topic). */
class CommunityClusterEventsTest {
    CommunityClusterIndexer indexer;
    CommunityClusterEvents events;

    @BeforeEach
    void setUp() { indexer = mock(CommunityClusterIndexer.class); events = new CommunityClusterEvents(indexer); }

    private static String customer(String type, String addresses) {
        return "{\"eventId\":\"e1\",\"eventType\":\"" + type + "\",\"source\":\"customerService\",\"timestamp\":\"2026-12-01T10:00:00Z\",\"payload\":{\"eventId\":\"x\",\"customerId\":\"c1\","
                + "\"eventType\":\"" + type + "\",\"customerPayload\":{\"id\":\"c1\",\"username\":\"customer1\",\"addresses\":" + addresses + "}}}";
    }
    private static final long T = Instant.parse("2026-12-01T10:00:00Z").toEpochMilli();

    @Test
    void aCustomerEventGivesThePinCodeOfThePrimaryAddress() {
        events.onCustomer(customer("CUSTOMER_UPDATED", "[{\"pincode\":\"560040\",\"primaryAddress\":false},{\"pincode\":\"560056\",\"primaryAddress\":true}]"));
        verify(indexer).customerLocated("c1", "560056", true, T);
    }

    @Test
    void theOtherSpellingOfThePrimaryFlagIsReadToo() {
        events.onCustomer(customer("CUSTOMER_CREATED", "[{\"pincode\":\"570001\",\"isPrimaryAddress\":true}]"));
        verify(indexer).customerLocated("c1", "570001", true, T);
    }

    @Test
    void addressesWithoutAPrimaryOneAndNoAddressesAreToldApart() {
        events.onCustomer(customer("CUSTOMER_UPDATED", "[{\"pincode\":\"560040\",\"primaryAddress\":false}]"));
        verify(indexer).customerLocated("c1", null, true, T);
        events.onCustomer(customer("CUSTOMER_UPDATED", "[]"));
        verify(indexer).customerLocated("c1", null, false, T);
    }

    @Test
    void aDeletedCustomerAndEventsOfOtherKindsAreHandledOrLeftAlone() {
        events.onCustomer(customer("CUSTOMER_DELETED", "[]"));
        verify(indexer).customerDeleted("c1", T);
        events.onCustomer(customer("CUSTOMER_LOGGED_IN", "[]"));
        verifyNoMoreInteractions(indexer);
    }

    @Test
    void membershipEventsGiveWhoJoinedOrLeftWhatAndWhen() {
        String joined = "{\"eventType\":\"USER_JOINED_COMMUNITY\",\"timestamp\":\"2026-12-01T10:00:00Z\",\"payload\":{\"communityId\":\"42\",\"customerId\":\"c1\",\"role\":\"MODERATOR\",\"occurredAt\":1234}}";
        String left = "{\"eventType\":\"USER_LEFT_COMMUNITY\",\"timestamp\":\"2026-12-01T10:00:00Z\",\"payload\":{\"communityId\":\"42\",\"customerId\":\"c1\",\"occurredAt\":1300}}";
        events.onMembership(joined);
        events.onMembership(left);
        verify(indexer).memberJoined("42", "c1", "MODERATOR", 1234L);
        verify(indexer).memberLeft("42", "c1", 1300L);
    }

    @Test
    void whatCannotBeUnderstoodIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> events.onMembership("not json"));
        assertThrows(IllegalArgumentException.class, () -> events.onMembership("{\"eventType\":\"USER_JOINED_COMMUNITY\",\"payload\":{\"communityId\":\"42\"}}"));
        assertThrows(IllegalArgumentException.class, () -> events.onCustomer("{\"eventType\":\"CUSTOMER_UPDATED\",\"payload\":{}}"));
        assertThrows(IllegalArgumentException.class, () -> events.onCustomer("[1,2]"));
        verifyNoInteractions(indexer);
    }
}
