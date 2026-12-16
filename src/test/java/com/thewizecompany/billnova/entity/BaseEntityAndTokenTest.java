package com.thewizecompany.billnova.entity;

import com.thewizecompany.billnova.support.TestData;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BaseEntityAndTokenTest {

    @Test
    void newEntityHasNullVersionSoSpringDataPersistsInsteadOfMerging() {
        // A non-null initial @Version made save() call merge(): the instance passed in never got its id.
        assertThat(TestData.client().getVersion()).isNull();
        assertThat(new Project().getVersion()).isNull();
    }

    @Test
    void markDeletedSetsFlagAndTimestamp() {
        Clients client = TestData.client();
        assertThat(client.isDeleted()).isFalse();

        client.markDeleted();

        assertThat(client.isDeleted()).isTrue();
        assertThat(client.getDeletedAt()).isBeforeOrEqualTo(Instant.now());
    }

    @Test
    void refreshTokenIsValidWhenNotRevokedAndNotExpired() {
        RefreshToken token = RefreshToken.builder()
                .userId(UUID.randomUUID()).tokenHash("h").expiry(Instant.now().plusSeconds(60)).build();
        assertThat(token.isValid()).isTrue();
        assertThat(token.isExpired()).isFalse();
    }

    @Test
    void refreshTokenIsInvalidAfterRevoke() {
        RefreshToken token = RefreshToken.builder()
                .userId(UUID.randomUUID()).tokenHash("h").expiry(Instant.now().plusSeconds(60)).build();
        token.revoke();
        assertThat(token.getIsRevoked()).isTrue();
        assertThat(token.isValid()).isFalse();
    }

    @Test
    void refreshTokenIsInvalidWhenExpired() {
        RefreshToken token = RefreshToken.builder()
                .userId(UUID.randomUUID()).tokenHash("h").expiry(Instant.now().minusSeconds(1)).build();
        assertThat(token.isExpired()).isTrue();
        assertThat(token.isValid()).isFalse();
    }

    @Test
    void refreshTokenIsNewUntilItHasAnId() {
        RefreshToken token = RefreshToken.builder()
                .userId(UUID.randomUUID()).tokenHash("h").expiry(Instant.now()).build();
        assertThat(token.isNew()).isTrue();
        token.setId(UUID.randomUUID());
        assertThat(token.isNew()).isFalse();
    }

    @Test
    void paymentAddAllocationLinksBothSides() {
        Payment payment = new Payment();
        PaymentAllocation allocation = new PaymentAllocation();

        payment.addAllocation(allocation);

        assertThat(payment.getAllocations()).containsExactly(allocation);
        assertThat(allocation.getPayment()).isSameAs(payment);
    }
}
