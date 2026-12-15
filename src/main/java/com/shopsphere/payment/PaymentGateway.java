package com.shopsphere.payment;

import com.shopsphere.entity.PaymentMethod;

import java.math.BigDecimal;

/**
 * Port to an external payment provider. The application ships with
 * {@link SimulatedPaymentGateway}; integrating a real provider means adding another
 * implementation of this interface. No other class needs to change.
 */
public interface PaymentGateway {

    GatewayResult charge(ChargeRequest request);

    GatewayResult refund(RefundRequest request);

    /**
     * @param transactionId our transaction id, sent to the provider as its idempotency key
     * @param outcome       only honoured by the simulator; real providers ignore it
     */
    record ChargeRequest(String transactionId, BigDecimal amount, PaymentMethod method, SimulatedOutcome outcome) {
    }

    record RefundRequest(String transactionId, BigDecimal amount, String reason) {
    }

    record GatewayResult(boolean successful, String failureReason) {

        public static GatewayResult success() {
            return new GatewayResult(true, null);
        }

        public static GatewayResult failure(String reason) {
            return new GatewayResult(false, reason);
        }
    }
}
